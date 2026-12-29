//! Workspace rules run on snapshots. Indices refer to the caller's original, locale-sorted list.
//! Neither JNI references nor Android view lifetimes are retained here.
use jni::{
    errors::{Error, JniError, Result},
    objects::{JClass, JIntArray, JLongArray, JObjectArray, JString},
    sys::{jboolean, jfloat, jint, jintArray},
    JNIEnv,
};
use std::cmp::Reverse;

// Protocol values are shared with WorkspacePolicy.java.
const ALL: i32 = -1;
const VIDEO: i32 = 0;
const GAME: i32 = 1;
const OTHER: i32 = 2;
const VIDEO_WORDS: &[&str] = &[
    "aweme",
    "bilibili",
    "kuaishou",
    "qiyi",
    "youku",
    "hunantv",
    "视频",
    "抖音",
    "哔哩",
    "快手",
    "优酷",
    "爱奇艺",
    "芒果",
];
const GAME_WORDS: &[&str] = &[
    "com.tencent.tmgp",
    "com.tencent.ig",
    "com.tencent.lol",
    "com.tencent.sgame",
    "com.mihoyo.",
    "com.hoyoverse.",
    "com.netease.hyxd",
    "com.netease.mc",
    "com.netease.party",
    "com.netease.onmyoji",
    "com.mojang.",
    "com.supercell.",
    "com.hypergryph.",
    "com.kurogame.",
    "王者荣耀",
    "和平精英",
    "原神",
    "崩坏",
    "星穹铁道",
    "绝区零",
    "明日方舟",
    "鸣潮",
    "第五人格",
    "蛋仔派对",
    "我的世界",
    "金铲铲",
    "英雄联盟",
    "部落冲突",
    "开心消消乐",
];

fn classify(package: &str, label: &str, video: bool, game: bool) -> i32 {
    if game {
        return GAME;
    }
    if video {
        return VIDEO;
    }
    // Launcher metadata is often missing from these packages, and their
    // localized titles do not always contain the word "video".
    if matches!(
        package,
        "tv.danmaku.bili"
            | "tv.danmaku.bilibilihd"
            | "com.tencent.qqlive"
            | "com.smile.gifmaker"
            | "com.ss.android.article.video"
            | "com.ss.android.ugc.aweme"
            | "com.google.android.youtube"
            | "org.videolan.vlc"
            | "com.netflix.mediaclient"
    ) {
        return VIDEO;
    }
    let mut text = String::with_capacity(package.len() + label.len() + 1);
    text.push_str(package);
    text.push(' ');
    text.push_str(label);
    text.make_ascii_lowercase();
    if VIDEO_WORDS.iter().any(|word| text.contains(word)) {
        VIDEO
    } else if GAME_WORDS.iter().any(|word| text.contains(word)) {
        GAME
    } else {
        OTHER
    }
}

fn directory(kinds: &[i32], category: i32) -> Vec<i32> {
    kinds
        .iter()
        .enumerate()
        .filter(|&(_, &kind)| matches!(kind, VIDEO | GAME) && (category == ALL || kind == category))
        .map(|(i, _)| i as i32)
        .collect()
}

fn score(package: &str, recent: i64) -> i64 {
    if recent != 0 {
        recent
    } else if package == "com.ss.android.ugc.aweme" {
        900
    } else if package == "tv.danmaku.bili" || package.contains("bilibili") {
        800
    } else {
        0
    }
}

// A saved pair member outranks recency only when opening that category explicitly.
fn ranked(
    packages: &[String],
    kinds: &[i32],
    recent: &[i64],
    category: i32,
    saved: &str,
) -> Vec<i32> {
    // Partial selection needs at most four entries. Index preserves the original
    // collated order even with many identical timestamps.
    let limit = if category == ALL { 4 } else { 1 };
    let mut top = Vec::with_capacity(limit + 1);
    for (i, &kind) in kinds.iter().enumerate() {
        if !matches!(kind, VIDEO | GAME) || (category != ALL && kind != category) {
            continue;
        }
        let pinned = category != ALL && !saved.is_empty() && packages[i] == saved;
        let entry = (Reverse((pinned, score(&packages[i], recent[i]))), i);
        let pos = top.partition_point(|item| item < &entry);
        if pos < limit {
            top.insert(pos, entry);
            top.truncate(limit);
        }
    }
    top.into_iter().map(|(_, i)| i as i32).collect()
}

fn next_video(kinds: &[i32], current: i32, direction: i32) -> i32 {
    if kinds.is_empty() || !matches!(direction, -1 | 1) {
        return -1;
    }
    let known = kinds.get(current as usize) == Some(&VIDEO);
    let len = kinds.len() as i64;
    let mut index = if known {
        i64::from(current)
    } else if direction > 0 {
        -1
    } else {
        0
    };
    for _ in 0..len - i64::from(known) {
        index = (index + i64::from(direction)).rem_euclid(len);
        if kinds[index as usize] == VIDEO {
            return index as i32;
        }
    }
    -1
}

#[derive(Clone, Copy)]
enum Event {
    Pick,
    Automatic,
    StartPair,
    ChooseGame,
    SingleVideo,
}
#[repr(i32)]
#[derive(Clone, Copy, Debug, PartialEq)]
enum Action {
    Keep,
    Close,
    Selected,
    Preferred,
    Reuse,
}
#[repr(i32)]
#[derive(Clone, Copy, Debug, PartialEq)]
enum Screen {
    Runtime,
    Videos,
    Games,
}
#[derive(Clone, Copy, Debug, PartialEq)]
struct Plan {
    paired: bool,
    upper: Action,
    lower: Action,
    screen: Screen,
}

fn pair_member(active: bool, available: bool) -> Action {
    if active {
        Action::Reuse
    } else if available {
        Action::Preferred
    } else {
        Action::Keep
    }
}

fn plan(event: Event, paired: bool, kind: i32, active: [bool; 2], available: [bool; 2]) -> Plan {
    use Action::*;
    use Screen::*;
    match event {
        Event::Pick | Event::Automatic => {
            let paired = paired && matches!(event, Event::Pick);
            let opposite = if paired { Keep } else { Close };
            let (upper, lower) = if kind == GAME {
                (opposite, Selected)
            } else {
                (Selected, opposite)
            };
            Plan {
                paired,
                upper,
                lower,
                screen: Runtime,
            }
        }
        Event::ChooseGame => Plan {
            paired: true,
            upper: Keep,
            lower: Keep,
            screen: Games,
        },
        Event::SingleVideo => Plan {
            paired: false,
            upper: Keep,
            lower: Close,
            screen: Runtime,
        },
        Event::StartPair => {
            let upper = pair_member(active[0], available[0]);
            let lower = pair_member(active[1], available[1]);
            let screen = if upper == Keep {
                Videos
            } else if lower == Keep {
                Games
            } else {
                Runtime
            };
            Plan {
                paired: true,
                upper,
                lower,
                screen,
            }
        }
    }
}

fn pages(total: i32) -> i32 {
    1 + (total.max(1) - 1) / 4
}
fn clamp_page(page: i32, count: i32) -> i32 {
    page.clamp(0, count.max(1) - 1)
}
fn visible_page(offset: i32, width: i32, count: i32) -> i32 {
    clamp_page((offset as f32 / width.max(1) as f32).round() as i32, count)
}
fn step(start: i32, dx: f32, count: i32) -> i32 {
    clamp_page(start.saturating_add(if dx > 0.0 { 1 } else { -1 }), count)
}
fn hero_page(start: i32, count: i32, dx: f32, dy: f32, threshold: i32, released: bool) -> i32 {
    if released && dx.is_finite() && dx.abs() > threshold as f32 && dx.abs() > dy.abs() * 1.35 {
        step(start, dx, count)
    } else {
        clamp_page(start, count)
    }
}
fn grid_page(start: i32, total: i32, width: i32, offset: i32, dx: f32, released: bool) -> i32 {
    let count = pages(total);
    if released && dx.is_finite() && dx.abs() > width as f32 * 0.18 {
        step(start, dx, count)
    } else {
        visible_page(offset, width, count)
    }
}

// Four [left, top, width, height] rectangles in physical pixels. An odd final row goes to the game.
fn layout(
    w: i32,
    h: i32,
    density: f32,
    top: i32,
    bottom: i32,
    hosted: bool,
    expanded: bool,
) -> [i32; 16] {
    let density = if density.is_finite() && density > 0.0 {
        density.min(32.0)
    } else {
        1.0
    };
    let dp = |value: f32| (value * density).round() as i32;
    let w = w.max(1);
    let h = h.max(1);
    let top = top.clamp(0, h / 2);
    let bottom = bottom.clamp(0, h / 2);
    let margin = dp(if w as f32 / density > 700.0 {
        32.0
    } else if w as f32 / density < 360.0 {
        12.0
    } else {
        22.0
    })
    .min(w / 4);
    let split = h / 2;
    let inner = (w - margin * 2).max(1);
    let lower_h = (h - split - bottom).max(1);
    let pad = dp(10.0).min(lower_h / 8);
    let panel_h = (lower_h - dp(24.0).min(lower_h / 4)).max(1);
    let title_top = (top + dp(8.0)).min((split - 1).max(0));
    let (upper_x, upper_y, upper_w, upper_h) = if hosted {
        (0, 0, w, split)
    } else {
        (margin, title_top, inner, (split - title_top).max(1))
    };
    let (side_y, side_w, side_h) = if expanded {
        (split + dp(12.0).min(lower_h / 8), dp(76.0).min(w), panel_h)
    } else {
        let height = dp(88.0).min(lower_h);
        (
            split + ((h - split - height - bottom) / 2).max(0),
            dp(24.0).min(w),
            height,
        )
    };
    [
        upper_x,
        upper_y,
        upper_w,
        upper_h,
        margin,
        split + pad,
        inner,
        panel_h,
        0,
        split,
        w,
        h - split,
        w - side_w,
        side_y,
        side_w,
        side_h,
    ]
}

// JNI array sizes and string lifetimes are checked here, separate from the pure rules above.
fn checked<T: Default>(env: &mut JNIEnv, f: impl FnOnce(&mut JNIEnv) -> Result<T>) -> T {
    match f(env) {
        Ok(value) => value,
        Err(error) => {
            if !env.exception_check().unwrap_or(true) {
                let _ = env.throw_new(
                    "java/lang/IllegalArgumentException",
                    format!("Workspace input: {error}"),
                );
            }
            T::default()
        }
    }
}
fn kinds(env: &JNIEnv, input: &JIntArray) -> Result<Vec<i32>> {
    let mut values = vec![0; env.get_array_length(input)? as usize];
    env.get_int_array_region(input, 0, &mut values)?;
    Ok(values)
}
fn output(env: &JNIEnv, values: &[i32]) -> Result<jintArray> {
    let result = env.new_int_array(values.len() as jint)?;
    env.set_int_array_region(&result, 0, values)?;
    Ok(result.into_raw())
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_classify(
    mut env: JNIEnv,
    _: JClass,
    package: JString,
    label: JString,
    video: jboolean,
    game: jboolean,
) -> jint {
    checked(&mut env, |env| {
        let package: String = env.get_string(&package)?.into();
        let label: String = env.get_string(&label)?.into();
        Ok(classify(&package, &label, video != 0, game != 0))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_slot(
    _: JNIEnv,
    _: JClass,
    kind: jint,
) -> jint {
    i32::from(kind == GAME)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_directory(
    mut env: JNIEnv,
    _: JClass,
    input: JIntArray,
    category: jint,
) -> jintArray {
    checked(&mut env, |env| {
        output(env, &directory(&kinds(env, &input)?, category))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_ranked(
    mut env: JNIEnv,
    _: JClass,
    packages: JObjectArray,
    input: JIntArray,
    timestamps: JLongArray,
    category: jint,
    saved: JString,
) -> jintArray {
    checked(&mut env, |env| {
        let count = env.get_array_length(&packages)?;
        if count != env.get_array_length(&input)? || count != env.get_array_length(&timestamps)? {
            return Err(Error::JniCall(JniError::InvalidArguments));
        }
        let saved: String = env.get_string(&saved)?.into();
        let kinds = kinds(env, &input)?;
        let mut recent = vec![0; count as usize];
        env.get_long_array_region(&timestamps, 0, &mut recent)?;
        let mut names = Vec::with_capacity(count as usize);
        for index in 0..count {
            let package = env.with_local_frame(8, |env| -> Result<String> {
                let name = JString::from(env.get_object_array_element(&packages, index)?);
                let value = env.get_string(&name)?.into();
                Ok(value)
            })?;
            names.push(package);
        }
        output(env, &ranked(&names, &kinds, &recent, category, &saved))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_nextVideo(
    mut env: JNIEnv,
    _: JClass,
    input: JIntArray,
    current: jint,
    direction: jint,
) -> jint {
    checked(&mut env, |env| {
        Ok(next_video(&kinds(env, &input)?, current, direction))
    })
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_plan(
    mut env: JNIEnv,
    _: JClass,
    event: jint,
    paired: jboolean,
    kind: jint,
    video: jboolean,
    game: jboolean,
    preferred_video: jboolean,
    preferred_game: jboolean,
) -> jintArray {
    checked(&mut env, |env| {
        let event = match event {
            0 => Event::Pick,
            1 => Event::Automatic,
            2 => Event::StartPair,
            3 => Event::ChooseGame,
            4 => Event::SingleVideo,
            _ => return Err(Error::JniCall(JniError::InvalidArguments)),
        };
        let p = plan(
            event,
            paired != 0,
            kind,
            [video != 0, game != 0],
            [preferred_video != 0, preferred_game != 0],
        );
        output(
            env,
            &[
                i32::from(p.paired),
                p.upper as i32,
                p.lower as i32,
                p.screen as i32,
            ],
        )
    })
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_runtime(
    _: JNIEnv,
    _: JClass,
    video: jboolean,
    game: jboolean,
) -> jint {
    if game != 0 {
        2
    } else {
        i32::from(video != 0)
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_layout(
    mut env: JNIEnv,
    _: JClass,
    w: jint,
    h: jint,
    density: jfloat,
    top: jint,
    bottom: jint,
    hosted: jboolean,
    expanded: jboolean,
) -> jintArray {
    checked(&mut env, |env| {
        output(
            env,
            &layout(w, h, density, top, bottom, hosted != 0, expanded != 0),
        )
    })
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_pages(
    _: JNIEnv,
    _: JClass,
    total: jint,
) -> jint {
    pages(total)
}
#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_visiblePage(
    _: JNIEnv,
    _: JClass,
    offset: jint,
    width: jint,
    count: jint,
) -> jint {
    visible_page(offset, width, count)
}
#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_heroPage(
    _: JNIEnv,
    _: JClass,
    start: jint,
    count: jint,
    dx: jfloat,
    dy: jfloat,
    threshold: jint,
    released: jboolean,
) -> jint {
    hero_page(start, count, dx, dy, threshold, released != 0)
}
#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_WorkspaceNative_gridPage(
    _: JNIEnv,
    _: JClass,
    start: jint,
    total: jint,
    width: jint,
    offset: jint,
    dx: jfloat,
    released: jboolean,
) -> jint {
    grid_page(start, total, width, offset, dx, released != 0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn narrow_modes_keep_panels_and_handle_inside_their_half() {
        for w in [320, 640, 1080, 1792, 2120] {
            for h in [480, 600, 1080, 1793, 2120] {
                for scale in [1.0, 2.0, 2.8125, 4.0] {
                    for expanded in [true, false] {
                        let b = layout(w, h, scale, 66, 120, false, expanded);
                        assert!(b[1] + b[3] <= h / 2);
                        for i in [4, 12] {
                            assert!(b[i] >= 0 && b[i] + b[i + 2] <= w);
                            assert!(b[i + 1] >= h / 2 && b[i + 1] + b[i + 3] <= h - 120);
                        }
                    }
                }
            }
        }
    }

    #[test]
    fn bounded_ranking_agrees_with_a_full_stable_sort() {
        for count in [0, 1, 3, 4, 5, 17, 63, 4096] {
            let packages: Vec<_> = (0..count).map(|i| format!("app.{i}")).collect();
            let kinds: Vec<_> = (0..count).map(|i| i % 3).collect();
            let times: Vec<_> = (0..count).map(|i| i64::from((i * 17) % 23)).collect();
            for kind in [ALL, VIDEO, GAME] {
                let mut expected = directory(&kinds, kind);
                expected.sort_by_key(|&i| Reverse((kind != ALL && i == 3, times[i as usize])));
                expected.truncate(if kind == ALL { 4 } else { 1 });
                assert_eq!(expected, ranked(&packages, &kinds, &times, kind, "app.3"));
            }
        }
    }

    #[test]
    fn launcher_metadata_and_localized_names() {
        assert_eq!(classify("tv.danmaku.bili", "B站", false, false), VIDEO);
        assert_eq!(classify("com.smile.gifmaker", "Kwai", false, false), VIDEO);
        assert_eq!(classify("unknown.aweme", "抖音", true, true), GAME);
        assert_eq!(
            classify("com.tencent.sgame", "王者荣耀", true, false),
            VIDEO
        );
        assert_eq!(classify("COM.HOYOVERSE.APP", "🚀", false, false), GAME);
        assert_eq!(classify("tv.danmaku.bili", "哔哩哔哩", false, false), VIDEO);
        assert_eq!(
            classify("com.netease.cloudmusic", "网易云音乐", false, false),
            OTHER
        );
    }

    #[test]
    fn recommendations_and_saved_pairs_are_independent() {
        let packages = [
            "one",
            "two",
            "com.ss.android.ugc.aweme",
            "bilibili.tv",
            "five",
            "six",
        ]
        .map(String::from);
        let kinds = [GAME, VIDEO, VIDEO, VIDEO, GAME, OTHER];
        let recent = [1000, 0, 0, 0, 1000, 2000];
        assert_eq!(ranked(&packages, &kinds, &recent, ALL, "two"), [0, 4, 2, 3]);
        assert_eq!(ranked(&packages, &kinds, &recent, VIDEO, "two"), [1]);
        assert_eq!(ranked(&packages, &kinds, &recent, VIDEO, "one"), [2]);
        assert_eq!(ranked(&packages, &kinds, &recent, GAME, "removed"), [0]);
        assert!(ranked(&[], &[], &[], ALL, "").is_empty());
    }

    #[test]
    fn only_explicit_pairing_keeps_both_apps() {
        use Action::*;
        for kind in [VIDEO, GAME, OTHER] {
            for paired in [false, true] {
                let automatic = plan(Event::Automatic, paired, kind, [true; 2], [true; 2]);
                assert!(!automatic.paired);
                assert_eq!(
                    (automatic.upper, automatic.lower),
                    if kind == GAME {
                        (Close, Selected)
                    } else {
                        (Selected, Close)
                    }
                );
                let pick = plan(Event::Pick, paired, kind, [false; 2], [true; 2]);
                assert_eq!(pick.paired, paired);
                assert_eq!(
                    if kind == GAME { pick.upper } else { pick.lower },
                    if paired { Keep } else { Close }
                );
            }
        }
        let chooser = plan(Event::ChooseGame, false, VIDEO, [true, false], [true; 2]);
        assert_eq!(
            chooser,
            Plan {
                paired: true,
                upper: Keep,
                lower: Keep,
                screen: Screen::Games
            }
        );
        let single = plan(Event::SingleVideo, true, GAME, [true; 2], [true; 2]);
        assert_eq!(
            single,
            Plan {
                paired: false,
                upper: Keep,
                lower: Close,
                screen: Screen::Runtime
            }
        );
    }

    #[test]
    fn missing_apps_open_the_correct_picker() {
        use Action::*;
        let pair = |active, available| plan(Event::StartPair, false, OTHER, active, available);
        assert_eq!(pair([false; 2], [false; 2]).screen, Screen::Videos);
        assert_eq!(
            pair([false; 2], [true, false]),
            Plan {
                paired: true,
                upper: Preferred,
                lower: Keep,
                screen: Screen::Games
            }
        );
        assert_eq!(
            pair([true, false], [true; 2]),
            Plan {
                paired: true,
                upper: Reuse,
                lower: Preferred,
                screen: Screen::Runtime
            }
        );
        assert_eq!(pair([true; 2], [false; 2]).lower, Reuse);
    }

    #[test]
    fn switch_cycles_only_videos_and_handles_adopted_apps() {
        let kinds = [GAME, VIDEO, GAME, VIDEO, OTHER, VIDEO];
        assert_eq!(next_video(&kinds, 1, -1), 5);
        assert_eq!(next_video(&kinds, 5, 1), 1);
        assert_eq!(next_video(&kinds, 1, 1), 3);
        assert_eq!(next_video(&kinds, -1, 1), 1);
        assert_eq!(next_video(&kinds, -1, -1), 5);
        assert_eq!(next_video(&[GAME, VIDEO], 1, 1), -1);
        assert_eq!(next_video(&[VIDEO], -1, 1), 0);
        assert_eq!(next_video(&[], -1, 1), -1);
        assert_eq!(next_video(&kinds, 1, 2), -1);
    }

    #[test]
    fn drag_snaps_once_and_clamps_to_pages() {
        assert_eq!([0, 1, 4, 5, 8, 9].map(pages), [1, 1, 1, 2, 2, 3]);
        assert_eq!(visible_page(149, 100, 4), 1);
        assert_eq!(visible_page(150, 100, 4), 2);
        assert_eq!(hero_page(1, 5, 2700.0, 0.0, 24, true), 2);
        assert_eq!(hero_page(1, 5, 36.0, 40.0, 24, true), 1);
        assert_eq!(hero_page(1, 5, 40.0, 0.0, 24, false), 1);
        assert_eq!(grid_page(0, 20, 100, 400, 1000.0, true), 1);
        assert_eq!(grid_page(1, 20, 100, 80, -18.0, true), 1);
        assert_eq!(grid_page(0, 0, 0, 0, f32::NAN, false), 0);
    }

    #[test]
    fn hinge_and_sidebar_layout_preserve_odd_pixels_and_insets() {
        let bounds = layout(900, 1001, 1.0, 30, 12, true, false);
        assert_eq!(&bounds[0..4], &[0, 0, 900, 500]);
        assert_eq!(&bounds[4..8], &[32, 510, 836, 465]);
        assert_eq!(&bounds[8..12], &[0, 500, 900, 501]);
        assert_eq!(&bounds[12..], &[876, 700, 24, 88]);
        let bounds = layout(900, 1001, 2.0, 30, 12, false, true);
        assert_eq!(&bounds[0..4], &[44, 46, 812, 454]);
        assert_eq!(&bounds[12..], &[748, 524, 152, 441]);
    }
}
