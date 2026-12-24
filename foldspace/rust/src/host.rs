//! Shizuku host decisions. JNI owns only call-local references. No process-global registry,
//! native pointers, or serialized Java objects cross a service or Binder boundary.

use jni::errors::Result;
use jni::objects::{JClass, JFloatArray, JIntArray, JObject, JString, JValue};
use jni::sys::{jboolean, jfloat, jfloatArray, jint, jlong, JNI_FALSE};
use jni::JNIEnv;

/// Two distinct positive Android display ids. Zero means the corresponding slot is free.
/// The sign bit stays clear, reserving -1 as the rejected-transition result.
#[derive(Clone, Copy, Default, PartialEq, Debug)]
struct Sessions([i32; 2]);

impl Sessions {
    fn decode(snapshot: i64) -> Self {
        Self([snapshot as i32, (snapshot >> 32) as i32])
    }

    fn encode(self) -> i64 {
        i64::from(self.0[0]) | (i64::from(self.0[1]) << 32)
    }

    fn locate(self, id: i32) -> Option<usize> {
        self.0.iter().position(|&display| id > 0 && display == id)
    }

    fn attach(mut self, slot: i32, id: i32) -> Option<Self> {
        if id <= 0 || self.locate(id).is_some() {
            return None;
        }
        let target = self.0.get_mut(slot as usize)?;
        if *target != 0 {
            return None;
        }
        *target = id;
        Some(self)
    }

    fn detach(mut self, id: i32) -> Self {
        if let Some(slot) = self.locate(id) {
            self.0[slot] = 0;
        }
        self
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_attach(
    _: JNIEnv,
    _: JClass,
    snapshot: jlong,
    slot: jint,
    id: jint,
) -> jlong {
    Sessions::decode(snapshot)
        .attach(slot, id)
        .map_or(-1, Sessions::encode)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_locate(
    _: JNIEnv,
    _: JClass,
    snapshot: jlong,
    id: jint,
) -> jint {
    Sessions::decode(snapshot)
        .locate(id)
        .map_or(-1, |slot| slot as i32)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_detach(
    _: JNIEnv,
    _: JClass,
    snapshot: jlong,
    id: jint,
) -> jlong {
    Sessions::decode(snapshot).detach(id).encode()
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_validSlot(
    _: JNIEnv,
    _: JClass,
    slot: jint,
) -> jboolean {
    matches!(slot, 0 | 1).into()
}

fn display_allowed(width: i32, height: i32, density: i32) -> bool {
    (160..=4096).contains(&width)
        && (120..=4096).contains(&height)
        && (120..=640).contains(&density)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_validDisplay(
    _: JNIEnv,
    _: JClass,
    width: jint,
    height: jint,
    density: jint,
) -> jboolean {
    display_allowed(width, height, density).into()
}

const START: i32 = -1;
const CANCEL: i32 = -2;
const PHYSICAL: i32 = 0;

/// Manual launches prefer an existing task. An automatic launch identifies one exact
/// foreground task, so never start a fresh activity when that task moved or disappeared.
fn launch_target(requested: i32, source: i32, candidates: &[i32]) -> i32 {
    if source != PHYSICAL || !candidates.len().is_multiple_of(2) {
        return CANCEL;
    }
    for pair in candidates.chunks_exact(2) {
        let (task, display) = (pair[0], pair[1]);
        if task >= 0 && display == PHYSICAL && (requested < 0 || requested == task) {
            return task;
        }
    }
    if requested < 0 {
        START
    } else {
        CANCEL
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_launchTarget(
    env: JNIEnv,
    _: JClass,
    requested: jint,
    source: jint,
    candidates: JIntArray,
) -> jint {
    // The Android bridge requests at most 100 running tasks per snapshot.
    if candidates.is_null() {
        return CANCEL;
    }
    let Ok(len @ 0..=200) = env.get_array_length(&candidates) else {
        return CANCEL;
    };
    let mut pairs = [0; 200];
    let snapshot = &mut pairs[..len as usize];
    if len != 0 && env.get_int_array_region(&candidates, 0, snapshot).is_err() {
        return CANCEL;
    }
    launch_target(requested, source, snapshot)
}

fn adoptable(pkg: &str, home: &str, activity_type: i32) -> bool {
    !matches!(pkg, "" | "com.mkf.foldspace" | "com.android.systemui")
        && pkg != home
        && !matches!(activity_type, 2 | 3)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_adoptable(
    mut env: JNIEnv,
    _: JClass,
    pkg: JString,
    home: JString,
    activity_type: jint,
) -> jboolean {
    let Ok(pkg) = env.get_string(&pkg) else {
        return JNI_FALSE;
    };
    let Ok(home) = env.get_string(&home) else {
        return JNI_FALSE;
    };
    adoptable(&String::from(pkg), &String::from(home), activity_type).into()
}

/// The platform bridge resolves all required Android APIs before creating a temporary
/// root. The sole reference to that root is local to this call. Never touch other roots.
fn restore_background(env: &mut JNIEnv, bridge: &JObject) -> Result<bool> {
    let root = env
        .call_method(bridge, "createRoot", "()Ljava/lang/Object;", &[])?
        .l()?;
    if root.is_null() {
        env.throw_new(
            "java/lang/IllegalStateException",
            "No background return root",
        )?;
        return Ok(false);
    }
    let args = [JValue::Object(&root)];
    let transaction = (|| -> Result<bool> {
        env.call_method(bridge, "lowerRoot", "(Ljava/lang/Object;)V", &args)?;
        env.call_method(bridge, "moveIntoRoot", "(Ljava/lang/Object;)V", &args)?;
        env.call_method(bridge, "detachAtBottom", "()V", &[])?;
        env.call_method(bridge, "commitAndConfirm", "()Z", &[])?.z()
    })();

    // Implement Java finally semantics. Never invoke a callback while an exception
    // is pending, nor attempt deletion if the child query failed or found children.
    let pending = if env.exception_check()? {
        let error = env.exception_occurred()?;
        env.exception_clear()?;
        Some(error)
    } else {
        None
    };
    if env
        .call_method(bridge, "empty", "(Ljava/lang/Object;)Z", &args)?
        .z()?
    {
        env.call_method(bridge, "delete", "(Ljava/lang/Object;)V", &args)?;
    }
    if let Some(error) = pending {
        env.throw(error)?;
    }
    transaction
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_restoreBackground(
    mut env: JNIEnv,
    _: JClass,
    bridge: JObject,
) -> jboolean {
    match restore_background(&mut env, &bridge) {
        Ok(confirmed) => confirmed.into(),
        Err(_) => {
            if matches!(env.exception_check(), Ok(false)) {
                let _ = env.throw_new(
                    "java/lang/IllegalStateException",
                    "Background return bridge failed",
                );
            }
            JNI_FALSE
        }
    }
}

fn seek_point(fraction: f32, line: [f32; 4], width: i32, height: i32) -> Option<[f32; 2]> {
    if !fraction.is_finite()
        || width <= 0
        || height <= 0
        || !line.iter().all(|x| (0.0..=1.0).contains(x))
        || line[2] - line[0] < 0.2
    {
        return None;
    }
    let t = fraction.clamp(0.0, 1.0);
    let pixel = |start: f32, end: f32, extent: i32| {
        ((start + t * (end - start)) * extent as f32).clamp(0.0, (extent - 1) as f32)
    };
    Some([
        pixel(line[0], line[2], width),
        pixel(line[1], line[3], height),
    ])
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_seekPoint(
    env: JNIEnv,
    _: JClass,
    fraction: jfloat,
    line: JFloatArray,
    width: jint,
    height: jint,
) -> jfloatArray {
    let invalid = std::ptr::null_mut();
    if line.is_null() || !matches!(env.get_array_length(&line), Ok(4)) {
        return invalid;
    }
    let mut points = [0.0; 4];
    if env.get_float_array_region(&line, 0, &mut points).is_err() {
        return invalid;
    }
    let Some(xy) = seek_point(fraction, points, width, height) else {
        return invalid;
    };
    let Ok(result) = env.new_float_array(2) else {
        return invalid;
    };
    if env.set_float_array_region(&result, 0, &xy).is_err() {
        return invalid;
    }
    result.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_seekCandidate(
    _: JNIEnv,
    _: JClass,
    width: jint,
    height: jint,
    center_y: jint,
    screen_width: jint,
    screen_height: jint,
) -> jboolean {
    (screen_width > 0
        && screen_height > 0
        && height > 0
        && width as f32 > screen_width as f32 * 0.25
        && (height as f32) < screen_height as f32 * 0.28
        && center_y as f32 > screen_height as f32 * 0.3)
        .into()
}

fn needs_restore(before: f32, after: f32) -> bool {
    (0.0..0.98).contains(&before) && (0.0..=1.0).contains(&after) && before - after > 0.035
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_needsRestore(
    _: JNIEnv,
    _: JClass,
    before: jfloat,
    after: jfloat,
) -> jboolean {
    needs_restore(before, after).into()
}

#[derive(PartialEq, Debug)]
#[repr(i32)]
enum Playback {
    Retry = 0,
    Changed = 1,
    Retained = 2,
    Restore = 3,
}

fn playback_action(changed: bool, rewound: bool, elapsed_ms: i64) -> Playback {
    if changed {
        Playback::Changed
    } else if rewound {
        Playback::Restore
    } else if elapsed_ms < 1000 {
        Playback::Retry
    } else {
        Playback::Retained
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_mediaAction(
    _: JNIEnv,
    _: JClass,
    duration: jlong,
    current_duration: jlong,
    same_media: jboolean,
    position: jlong,
    current_position: jlong,
    elapsed_ms: jlong,
) -> jint {
    playback_action(
        duration <= 0 || duration != current_duration || same_media == JNI_FALSE,
        current_position.saturating_add(1200) < position,
        elapsed_ms,
    ) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_HostNative_nativeAction(
    _: JNIEnv,
    _: JClass,
    before: jfloat,
    after: jfloat,
    elapsed_ms: jlong,
) -> jint {
    playback_action(false, needs_restore(before, after), elapsed_ms) as jint
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn slots_are_isolated_even_at_maximum_android_ids() {
        let both = Sessions::default()
            .attach(1, i32::MAX)
            .unwrap()
            .attach(0, 5)
            .unwrap();
        assert!(both.encode() > 0);
        assert_eq!(Sessions::decode(both.encode()), both);
        assert_eq!(both.locate(0), None);
        assert_eq!(both.attach(1, 10), None);
        let lower = both.detach(5);
        assert_eq!(lower.attach(0, i32::MAX), None);
        assert_eq!(lower.attach(-1, 1), None);
        assert_eq!(lower.attach(0, 0), None);
        let replacement = lower.attach(0, 12).unwrap();
        assert_eq!(replacement.detach(5), replacement);
        assert_eq!(replacement.locate(i32::MAX), Some(1));
    }

    #[test]
    fn automatic_adoption_never_relaunches_a_stale_task() {
        let candidates = [5, 4, 3, 0, 4, 0];
        assert_eq!(launch_target(-1, 0, &candidates), 3);
        assert_eq!(launch_target(4, 0, &candidates), 4);
        assert_eq!(launch_target(5, 0, &candidates), CANCEL);
        assert_eq!(launch_target(7, 0, &candidates), CANCEL);
        assert_eq!(launch_target(4, 7, &candidates), CANCEL);
        assert_eq!(launch_target(-1, 0, &[]), START);
        assert_eq!(launch_target(-1, 0, &[4]), CANCEL);
        assert!(!adoptable("launcher", "launcher", 1));
        assert!(!adoptable("system", "launcher", 3));
        assert!(!adoptable("com.mkf.foldspace", "", 1));
        assert!(adoptable("video", "launcher", 1));
    }

    #[test]
    fn bounded_seek_and_display_constraints() {
        assert!(display_allowed(160, 120, 120));
        assert!(display_allowed(4096, 4096, 640));
        assert!(!display_allowed(159, 120, 120));
        assert!(!display_allowed(1800, 840, 641));
        assert_eq!(
            seek_point(1.5, [0.0, 1.0, 1.0, 1.0], 100, 50),
            Some([99.0, 49.0])
        );
        assert_eq!(seek_point(f32::NAN, [0.0, 0.0, 1.0, 1.0], 100, 50), None);
        assert_eq!(seek_point(0.5, [0.0, 0.0, f32::NAN, 1.0], 100, 50), None);
    }

    #[test]
    fn never_seek_after_media_change_or_minor_drift() {
        assert_eq!(playback_action(true, true, 300), Playback::Changed);
        assert_eq!(playback_action(false, true, 300), Playback::Restore);
        assert_eq!(playback_action(false, false, 999), Playback::Retry);
        assert_eq!(playback_action(false, false, 1000), Playback::Retained);
        assert!(!needs_restore(0.98, 0.1));
        assert!(!needs_restore(0.99, 0.0));
        assert!(!needs_restore(0.32, 0.3));
        assert!(needs_restore(0.32, 0.1));
    }
}
