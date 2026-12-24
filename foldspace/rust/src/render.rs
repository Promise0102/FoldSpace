//! CPU-side glass, texture sampling and touch geometry. Android retains the
//! RenderNode, Bitmap, Matrix and MotionEvent so no frame or pointer crosses JNI.
use jni::{
    objects::{JClass, JFloatArray},
    sys::{jboolean, jfloat, jint, jlong},
    JNIEnv,
};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Size {
    width: i32,
    height: i32,
}

impl Size {
    fn valid(self) -> bool {
        self.width > 0 && self.height > 0
    }

    // Keep the previous aspect ratio and bound both axes even after rotation.
    fn thumbnail(self) -> Self {
        let longest = i64::from(self.width.max(self.height)).max(480);
        let scale = |side: i32| ((i64::from(side) * 480 + longest / 2) / longest).max(1) as i32;
        Self {
            width: scale(self.width),
            height: scale(self.height),
        }
    }
}

#[derive(Debug, PartialEq, Eq)]
enum Sample {
    Skip,
    Reuse,
    Record(Size),
}

fn sample(thumb: bool, source: Size, cached: Size, now: i64, previous: i64) -> Sample {
    if !source.valid() || now < 0 {
        return Sample::Skip;
    }
    let (target, period) = if thumb {
        (source.thumbnail(), 100)
    } else {
        (source, 50)
    };
    // A missing display list or a resized texture is dirty immediately. A
    // backwards clock must not leave a frame pinned indefinitely.
    if cached == target && previous >= 0 && now >= previous && now - previous < period {
        Sample::Reuse
    } else {
        Sample::Record(target)
    }
}

/// JNI encodes Skip = -1, Reuse = 0, otherwise two positive pixel dimensions.
#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_RenderNative_sample(
    _: JNIEnv,
    _: JClass,
    thumbnail: jboolean,
    width: jint,
    height: jint,
    cached_width: jint,
    cached_height: jint,
    now: jlong,
    previous: jlong,
) -> jlong {
    match sample(
        thumbnail != 0,
        Size { width, height },
        Size {
            width: cached_width,
            height: cached_height,
        },
        now,
        previous,
    ) {
        Sample::Skip => -1,
        Sample::Reuse => 0,
        Sample::Record(size) => (i64::from(size.width) << 32) | i64::from(size.height),
    }
}

fn glass(size: Size, density: f32, corner_dp: f32, pressed: bool) -> Option<[f32; 16]> {
    if !size.valid()
        || !density.is_finite()
        || density <= 0.0
        || !corner_dp.is_finite()
        || corner_dp < 0.0
    {
        return None;
    }
    let w = size.width as f32;
    let h = size.height as f32;
    // Field order matches RenderNative.Glass. Use the same physical outline
    // for the fallback path and the refractive shader.
    let values = [
        (corner_dp * density).round().min(w.min(h) / 2.0),
        (w.max(h) * 0.85).max(1.0),
        density.round() * 0.5,
        (density * 0.65).max(1.0),
        (h * 0.46).min(12.0 * density),
        if pressed { -10.0 } else { -7.0 } * density,
        5.0 * density,
        0.22,
        0.36,
        0.04,
        0.07,
        1.10,
        0.30,
        0.44,
        0.66,
        0.28,
    ];
    values.iter().all(|v| v.is_finite()).then_some(values)
}

fn write_floats(env: &JNIEnv, out: &JFloatArray, data: &[f32]) -> jboolean {
    // Buffers are owned and reused by the view. Reject invalid JNI inputs before writing.
    (!out.is_null()
        && env
            .get_array_length(out)
            .is_ok_and(|len| len as usize >= data.len())
        && env.set_float_array_region(out, 0, data).is_ok()) as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_RenderNative_glass(
    env: JNIEnv,
    _: JClass,
    width: jint,
    height: jint,
    density: jfloat,
    corner_dp: jfloat,
    pressed: jboolean,
    out: JFloatArray,
) -> jboolean {
    match glass(Size { width, height }, density, corner_dp, pressed != 0) {
        Some(values) => write_floats(&env, &out, &values),
        None => 0,
    }
}

/// The gesture pad can be laid out before or after the hosted texture.
/// An absent pad disables mapping but the upper swipe still works in dual mode.
fn controls(display: Size, pad: Size, density: f32) -> Option<[f32; 5]> {
    if !display.valid() || !density.is_finite() || density <= 0.0 {
        return None;
    }
    let width = display.width as f32;
    let (sx, sy) = if pad.valid() {
        (
            width / pad.width as f32,
            display.height as f32 / pad.height as f32,
        )
    } else {
        (0.0, 0.0)
    };
    let threshold = (width * 0.18)
        .max((48.0 * density).round())
        .min((110.0 * density).round());
    if !threshold.is_finite() || threshold <= 0.0 {
        return None;
    }
    Some([sx, sy, threshold, width * 0.16, 0.24])
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_RenderNative_controls(
    env: JNIEnv,
    _: JClass,
    width: jint,
    height: jint,
    pad_width: jint,
    pad_height: jint,
    density: jfloat,
    out: JFloatArray,
) -> jboolean {
    match controls(
        Size { width, height },
        Size {
            width: pad_width,
            height: pad_height,
        },
        density,
    ) {
        Some(values) => write_floats(&env, &out, &values),
        None => 0,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const DISPLAY: Size = Size {
        width: 1920,
        height: 1080,
    };
    const THUMB: Size = Size {
        width: 480,
        height: 270,
    };

    #[test]
    fn sampling_respects_both_clocks_and_resize() {
        assert_eq!(sample(false, DISPLAY, DISPLAY, 100, 51), Sample::Reuse);
        assert_eq!(
            sample(false, DISPLAY, DISPLAY, 101, 51),
            Sample::Record(DISPLAY)
        );
        assert_eq!(sample(true, DISPLAY, THUMB, 150, 51), Sample::Reuse);
        assert_eq!(sample(true, DISPLAY, THUMB, 151, 51), Sample::Record(THUMB));
        assert_eq!(
            sample(true, DISPLAY, DISPLAY, 52, 51),
            Sample::Record(THUMB)
        );
        assert_eq!(sample(true, DISPLAY, THUMB, 20, 51), Sample::Record(THUMB));
        assert_eq!(
            sample(false, DISPLAY, DISPLAY, 0, -1),
            Sample::Record(DISPLAY)
        );
        assert_eq!(
            sample(
                false,
                Size {
                    width: 0,
                    height: 1
                },
                THUMB,
                100,
                0
            ),
            Sample::Skip
        );
    }

    #[test]
    fn thumbnails_are_bounded_in_both_orientations() {
        for w in [1, 40, 479, 480, 481, 719, 1920, 4096, i32::MAX] {
            for h in [1, 90, 433, 600, 1200, i32::MAX] {
                let thumb = Size {
                    width: w,
                    height: h,
                }
                .thumbnail();
                assert!((1..=480.min(w)).contains(&thumb.width));
                assert!((1..=480.min(h)).contains(&thumb.height));
                assert_eq!(thumb.width.max(thumb.height), w.max(h).min(480));
                let error =
                    i64::from(thumb.width) * i64::from(h) - i64::from(thumb.height) * i64::from(w);
                assert!(error.abs() <= i64::from(w.max(h)));
            }
        }
    }

    #[test]
    fn glass_matches_physical_outline_and_press() {
        let small = Size {
            width: 13,
            height: 7,
        };
        let a = glass(small, 2.0, 20.0, false).unwrap();
        let b = glass(small, 2.0, 20.0, true).unwrap();
        assert_eq!(a[0], 3.5);
        assert_eq!(a[4], 7.0 * 0.46);
        assert_eq!((a[5], b[5]), (-14.0, -20.0));
        assert!(glass(small, f32::NAN, 20.0, false).is_none());
        assert!(glass(small, 2.0, -1.0, false).is_none());
        assert!(glass(small, f32::MAX, 20.0, false).is_none());
    }

    #[test]
    fn touch_and_drag_dimensions_are_independent() {
        let values = controls(DISPLAY, THUMB, 2.0).unwrap();
        assert_eq!(&values[..3], &[4.0, 4.0, 220.0]);
        let absent = Size {
            width: 0,
            height: 10,
        };
        let dual = controls(THUMB, absent, 2.0).unwrap();
        assert_eq!(&dual[..3], &[0.0, 0.0, 96.0]);
        assert!(controls(absent, DISPLAY, 2.0).is_none());
    }
}
