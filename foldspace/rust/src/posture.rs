//! Sensor, swipe and manual rotation policies. Time is an explicit monotonic
//! input from Android so the exact same state transitions can run on a host.
use jni::{
    objects::{JClass, JLongArray},
    sys::{jboolean, jfloat, jint, jlong},
    JNIEnv,
};

const HOLD_MS: i64 = 3_000;
const POLL_MS: i32 = 150;
const LANDSCAPE_SETTLE_MS: i64 = 350;
const ROTATION_TIMEOUT_MS: i64 = 5_000;
const CLOSE_TIMEOUT_MS: i32 = 1_500;

fn valid(angle: f32) -> bool {
    (0.0..=180.0).contains(&angle)
}

fn candidate(angle: f32) -> bool {
    (110.0..=140.0).contains(&angle)
}

#[derive(Default, Debug)]
struct Fold {
    hovering: bool,
    // Only the opposite posture can be pending, so no target flag is needed.
    since: Option<i64>,
}

impl Fold {
    fn step(&mut self, now: i64, reading: Option<f32>) -> bool {
        if let Some(angle) = reading {
            if !valid(angle) || candidate(angle) == self.hovering {
                self.since = None;
                return false;
            }
            self.since.get_or_insert(now);
        }
        if self.delay(now) != Some(0) {
            return false;
        }
        self.hovering = !self.hovering;
        self.since = None;
        true
    }

    fn delay(&self, now: i64) -> Option<i64> {
        self.since
            .map(|since| HOLD_MS.saturating_sub(now.saturating_sub(since)).max(0))
    }
}

#[repr(i32)]
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Swipe {
    Ended = 0,
    Tracking = 1,
    Horizontal = 2,
    PassThrough = 3,
}

impl Swipe {
    fn from_mode(mode: i32) -> Self {
        match mode {
            1 => Self::Tracking,
            2 => Self::Horizontal,
            3 => Self::PassThrough,
            _ => Self::Ended,
        }
    }

    fn update(self, dx: f32, dy: f32, pointers: i32, slop: f32) -> Self {
        if matches!(self, Self::Ended | Self::PassThrough) {
            return self;
        }
        if pointers != 1 || !dx.is_finite() || !dy.is_finite() {
            return Self::PassThrough;
        }
        if self == Self::Tracking {
            if dx.abs() > slop && horizontal(dx, dy) {
                return Self::Horizontal;
            }
            if dy.abs() > slop {
                return Self::PassThrough;
            }
        }
        self
    }

    // The caller consumes the mode before calling this, so a second UP cannot
    // switch a second application. An UP without an intermediate MOVE is valid.
    fn finish(self, dx: f32, dy: f32, slop: f32, threshold: f32) -> i32 {
        if self.update(dx, dy, 1, slop) != Self::Horizontal
            || !horizontal(dx, dy)
            || !threshold.is_finite()
            || dx.abs() < threshold
        {
            0
        } else if dx < 0.0 {
            1
        } else {
            -1
        }
    }
}

fn horizontal(dx: f32, dy: f32) -> bool {
    dx.abs() > dy.abs() * 1.35
}

fn landscape(width: i32, height: i32, rotation: i32) -> bool {
    if width <= 0 || height <= 0 {
        return false;
    }
    match rotation {
        0 | 2 => width > height,
        1 | 3 => height > width,
        _ => false,
    }
}

const LANDSCAPE: i32 = 0;
fn orientation_target(opening: bool, original: i32, current: i32) -> Option<i32> {
    // A newer explicit Activity request always wins over our saved value.
    if opening {
        (current != LANDSCAPE).then_some(LANDSCAPE)
    } else {
        (current == LANDSCAPE && original != LANDSCAPE).then_some(original)
    }
}

#[derive(Debug, Eq, PartialEq)]
enum Verification {
    Poll,
    Confirmed,
    ActivityTimeout,
    DisplayTimeout,
}

struct Rotation {
    started: i64,
    wide_since: Option<i64>,
}

impl Rotation {
    fn step(&mut self, now: i64, attached: bool, wide: bool) -> Verification {
        if attached && wide {
            let since = *self.wide_since.get_or_insert(now);
            if now.saturating_sub(since) >= LANDSCAPE_SETTLE_MS {
                return Verification::Confirmed;
            }
        } else {
            self.wide_since = None;
        }
        if now.saturating_sub(self.started) < ROTATION_TIMEOUT_MS {
            Verification::Poll
        } else if attached {
            Verification::DisplayTimeout
        } else {
            Verification::ActivityTimeout
        }
    }
}

// Small per-instance state arrays live on the Java heap. Region access copies
// two longs, never pins a VM array or retains a pointer to a Java object.
fn state_step<T>(
    env: &JNIEnv,
    state: &JLongArray,
    transition: impl FnOnce(&mut [i64; 2]) -> T,
) -> jni::errors::Result<T> {
    let mut pair = [0; 2];
    env.get_long_array_region(state, 0, &mut pair)?;
    let result = transition(&mut pair);
    env.set_long_array_region(state, 0, &pair)?;
    Ok(result)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_holdMillis(
    _: JNIEnv,
    _: JClass,
) -> jlong {
    HOLD_MS
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_valid(
    _: JNIEnv,
    _: JClass,
    angle: jfloat,
) -> jboolean {
    valid(angle) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_candidate(
    _: JNIEnv,
    _: JClass,
    angle: jfloat,
) -> jboolean {
    candidate(angle) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_foldStep(
    env: JNIEnv,
    _: JClass,
    state: JLongArray,
    now: jlong,
    has_reading: jboolean,
    angle: jfloat,
) -> jboolean {
    state_step(&env, &state, |pair| {
        let mut fold = Fold {
            hovering: pair[0] != 0,
            since: (pair[1] >= 0).then_some(pair[1]),
        };
        let changed = fold.step(now, (has_reading != 0).then_some(angle));
        *pair = [fold.hovering as i64, fold.since.unwrap_or(-1)];
        changed as jboolean
    })
    .unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_foldDelay(
    _: JNIEnv,
    _: JClass,
    since: jlong,
    now: jlong,
) -> jlong {
    Fold {
        hovering: false,
        since: (since >= 0).then_some(since),
    }
    .delay(now)
    .unwrap_or(-1)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_swipeMove(
    _: JNIEnv,
    _: JClass,
    mode: jint,
    dx: jfloat,
    dy: jfloat,
    pointers: jint,
    slop: jfloat,
) -> jint {
    Swipe::from_mode(mode).update(dx, dy, pointers, slop) as jint
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_swipeFinish(
    _: JNIEnv,
    _: JClass,
    mode: jint,
    dx: jfloat,
    dy: jfloat,
    slop: jfloat,
    threshold: jfloat,
) -> jint {
    Swipe::from_mode(mode).finish(dx, dy, slop, threshold)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_landscape(
    _: JNIEnv,
    _: JClass,
    width: jint,
    height: jint,
    rotation: jint,
) -> jboolean {
    landscape(width, height, rotation) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_rotationStep(
    env: JNIEnv,
    _: JClass,
    state: JLongArray,
    now: jlong,
    attached: jboolean,
    width: jint,
    height: jint,
    rotation: jint,
) -> jint {
    state_step(&env, &state, |pair| {
        let mut check = Rotation {
            started: pair[0],
            wide_since: (pair[1] >= 0).then_some(pair[1]),
        };
        let result = check.step(now, attached != 0, landscape(width, height, rotation));
        pair[1] = check.wide_since.unwrap_or(-1);
        match result {
            Verification::Poll => POLL_MS,
            Verification::Confirmed => 0,
            Verification::ActivityTimeout => -1,
            Verification::DisplayTimeout => -2,
        }
    })
    .unwrap_or(-2)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_closeTimeoutMillis(
    _: JNIEnv,
    _: JClass,
) -> jint {
    CLOSE_TIMEOUT_MS
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_PostureNative_orientationTarget(
    _: JNIEnv,
    _: JClass,
    opening: jboolean,
    original: jint,
    current: jint,
) -> jint {
    orientation_target(opening != 0, original, current).unwrap_or(i32::MIN)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn inclusive_dwell_is_symmetric_without_repeated_samples() {
        let mut fold = Fold::default();
        for (time, angle) in [(0, 110.), (1_000, 140.), (2_999, 111.)] {
            assert!(!fold.step(time, Some(angle)));
        }
        assert_eq!(fold.delay(2_999), Some(1));
        assert!(fold.step(3_000, None) && fold.hovering);
        assert!(!fold.step(4_000, Some(141.)));
        assert!(fold.step(7_000, Some(90.)) && !fold.hovering);
        assert!(!fold.step(8_000, None));
    }

    #[test]
    fn invalid_readings_reset_pending_but_preserve_stable_posture() {
        for invalid in [f32::NAN, f32::INFINITY, -0.1, 181.] {
            let mut fold = Fold::default();
            fold.step(0, Some(120.));
            assert!(!fold.step(3_000, Some(invalid)));
            assert!(!fold.step(4_000, None));
            fold.step(5_000, Some(120.));
            assert!(fold.step(8_000, None));
            fold.step(9_000, Some(180.));
            assert!(!fold.step(12_000, Some(invalid)));
            assert!(fold.hovering && fold.delay(13_000).is_none());
        }
    }

    #[test]
    fn handoff_is_sticky_and_release_rechecks_direction() {
        let vertical = Swipe::Tracking.update(2., 15., 1, 10.);
        assert_eq!(vertical.finish(200., 20., 10., 60.), 0);
        let horizontal = Swipe::Tracking.update(-20., 3., 1, 10.);
        assert_eq!(horizontal.finish(-60., 0., 10., 60.), 1);
        assert_eq!(horizontal.finish(-60., 50., 10., 60.), 0);
        let multi = horizontal.update(-40., 0., 2, 10.);
        assert_eq!(multi.finish(-200., 0., 10., 60.), 0);
        assert_eq!(Swipe::Ended.finish(200., 0., 10., 60.), 0);
        assert_eq!(Swipe::Tracking.finish(60., 0., 10., 60.), -1);
    }

    #[test]
    fn physical_rotation_requires_a_continuous_attached_landscape_window() {
        assert!(landscape(1920, 1792, 0));
        assert!(landscape(1080, 2120, 3));
        assert!(!landscape(1920, 1792, 1));
        assert!(!landscape(1920, 1792, 4));
        let mut check = Rotation {
            started: 0,
            wide_since: None,
        };
        assert_eq!(check.step(0, false, true), Verification::Poll);
        assert_eq!(check.step(500, true, true), Verification::Poll);
        assert_eq!(check.step(849, true, false), Verification::Poll);
        assert_eq!(check.step(900, true, true), Verification::Poll);
        assert_eq!(check.step(1_249, true, true), Verification::Poll);
        assert_eq!(check.step(1_250, true, true), Verification::Confirmed);
    }

    #[test]
    fn orientation_timeout_and_restoration_preserve_other_window_requests() {
        let mut check = Rotation {
            started: 100,
            wide_since: None,
        };
        assert_eq!(check.step(5_099, false, true), Verification::Poll);
        assert_eq!(
            check.step(5_100, false, true),
            Verification::ActivityTimeout
        );
        assert_eq!(check.step(5_100, true, false), Verification::DisplayTimeout);
        assert_eq!(orientation_target(true, -1, -1), Some(0));
        assert_eq!(orientation_target(false, -1, 0), Some(-1));
        assert_eq!(orientation_target(false, -1, 1), None);
        assert_eq!(orientation_target(true, 0, 0), None);
    }
}
