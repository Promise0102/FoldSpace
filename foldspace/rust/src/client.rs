//! Connection decisions run on the Android main thread. The worker holds the Binder
//! and display id, and processes all requests (including release) in submission order.
use jni::{
    objects::JClass,
    sys::{jboolean, jint},
    JNIEnv,
};

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(i32)]
enum Phase {
    New,
    Waiting,
    Binding,
    Connected,
    Failed,
    Closing,
    Closed,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(i32)]
enum Effect {
    None,
    Request,
    Bind,
    Create,
    Offline,
    Denied,
    Disconnected,
    Release,
    Unbind,
    Finish,
}

#[derive(Clone, Copy)]
enum Event {
    Prepare {
        online: bool,
        authorized: bool,
        prompt_pending: bool,
    },
    Permission(bool),
    Bound(bool),
    Lost,
    Failed,
    Close,
    Released,
}

fn transition(phase: Phase, event: Event) -> (Phase, Effect) {
    use Effect::*;
    use Phase::*;
    match (phase, event) {
        (New, Event::Prepare { online: false, .. }) => (Failed, Offline),
        (
            New,
            Event::Prepare {
                authorized: true, ..
            },
        )
        | (Waiting, Event::Permission(true)) => (Binding, Bind),
        (New, Event::Prepare { prompt_pending, .. }) => {
            (Waiting, if prompt_pending { None } else { Request })
        }
        (Waiting, Event::Permission(false)) => (Failed, Denied),
        (Binding, Event::Bound(true)) => (Connected, Create),
        (Binding, Event::Bound(false)) | (Binding | Connected, Event::Lost) => {
            (Failed, Disconnected)
        }
        (Waiting | Binding, Event::Failed) => (Failed, None),
        (Closing, Event::Released) => (Closed, Finish),
        (Closing | Closed, _) => (phase, None),
        (_, Event::Close) => (Closing, Release),
        _ => (phase, None),
    }
}

// A successful bind needs one unbind even when the service disconnects or
// the surface is released before the first connection callback.
const BOUND: i32 = 0x10;

fn step(state: i32, event: Event) -> i32 {
    let phase = match state & 0xf {
        0 => Phase::New,
        1 => Phase::Waiting,
        2 => Phase::Binding,
        3 => Phase::Connected,
        4 => Phase::Failed,
        5 => Phase::Closing,
        _ => Phase::Closed,
    };
    let (next, mut effect) = transition(phase, event);
    let mut bound = state & BOUND;
    if effect == Effect::Bind {
        bound = BOUND;
    }
    if matches!(event, Event::Failed) && phase == Phase::Binding {
        bound = 0;
    }
    if effect == Effect::Finish && bound != 0 {
        effect = Effect::Unbind;
        bound = 0;
    }
    next as i32 | bound | ((effect as i32) << 8)
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_ClientNative_step(
    _: JNIEnv,
    _: JClass,
    state: jint,
    event: jint,
    first: jboolean,
    second: jboolean,
    third: jboolean,
) -> jint {
    let event = match event {
        1 => Event::Prepare {
            online: first != 0,
            authorized: second != 0,
            prompt_pending: third != 0,
        },
        2 => Event::Permission(first != 0),
        3 => Event::Bound(first != 0),
        4 => Event::Lost,
        5 => Event::Failed,
        6 => Event::Close,
        7 => Event::Released,
        _ => return state & 0xff,
    };
    step(state, event)
}

#[repr(i32)]
#[derive(Debug, PartialEq)]
enum Auto {
    Idle,
    Resume,
    Enable,
    AskOverlay,
    OverlayDenied,
    MissingSensor,
}

fn auto(request: bool, awaiting: bool, saved: bool, sensor: bool, overlay: bool) -> Auto {
    if request || awaiting {
        if !sensor {
            Auto::MissingSensor
        } else if overlay {
            Auto::Enable
        } else if awaiting {
            Auto::OverlayDenied
        } else {
            Auto::AskOverlay
        }
    } else if saved && sensor && overlay {
        Auto::Resume
    } else {
        Auto::Idle
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_ClientNative_autoMonitor(
    _: JNIEnv,
    _: JClass,
    request: jboolean,
    awaiting: jboolean,
    saved: jboolean,
    sensor: jboolean,
    overlay: jboolean,
) -> jint {
    auto(
        request != 0,
        awaiting != 0,
        saved != 0,
        sensor != 0,
        overlay != 0,
    ) as jint
}

/// Only the explicit settings action may use RequestRoot. A persisted choice is
/// not proof of authorization. A running display always keeps its original binding.
#[repr(i32)]
#[derive(Debug, Eq, PartialEq)]
enum Access {
    Shizuku,
    RequestRoot,
    Connected,
    SwitchBack,
    Cancel,
    Draining,
}

fn access(selected: bool, preview: bool, ready: bool, pending: bool, draining: bool) -> Access {
    if draining {
        Access::Draining
    } else if pending {
        Access::Cancel
    } else if !preview {
        if selected {
            Access::SwitchBack
        } else {
            Access::Shizuku
        }
    } else if selected && ready {
        Access::Connected
    } else {
        Access::RequestRoot
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_ClientNative_access(
    _: JNIEnv,
    _: JClass,
    selected: jboolean,
    preview: jboolean,
    ready: jboolean,
    pending: jboolean,
    draining: jboolean,
) -> jint {
    access(
        selected != 0,
        preview != 0,
        ready != 0,
        pending != 0,
        draining != 0,
    ) as jint
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn root_selection_is_distinct_from_a_verified_connection() {
        use Access::*;
        assert_eq!(access(false, false, false, false, false), Shizuku);
        assert_eq!(access(false, true, false, false, false), RequestRoot);
        assert_eq!(access(true, true, false, false, false), RequestRoot);
        assert_eq!(access(true, true, true, false, false), Connected);
        assert_eq!(access(true, false, true, false, false), SwitchBack);
        assert_eq!(access(true, false, false, false, false), SwitchBack);
    }

    #[test]
    fn no_second_request_during_authorization_or_release() {
        for selected in [false, true] {
            for preview in [false, true] {
                for ready in [false, true] {
                    assert_eq!(
                        access(selected, preview, ready, true, false),
                        Access::Cancel
                    );
                    for pending in [false, true] {
                        assert_eq!(
                            access(selected, preview, ready, pending, true),
                            Access::Draining
                        );
                    }
                }
            }
        }
    }

    #[test]
    fn simultaneous_slots_share_permission_then_bind_independently() {
        let prepare = |pending| Event::Prepare {
            online: true,
            authorized: false,
            prompt_pending: pending,
        };
        let a = step(0, prepare(false));
        let b = step(0, prepare(true));
        assert_eq!(a >> 8, Effect::Request as i32);
        assert_eq!(b >> 8, Effect::None as i32);
        for state in [a, b] {
            let bind = step(state, Event::Permission(true));
            assert_eq!(bind >> 8, Effect::Bind as i32);
            assert_eq!(step(bind, Event::Permission(true)) >> 8, 0);
            let ready = step(bind, Event::Bound(true));
            assert_eq!(ready >> 8, Effect::Create as i32);
            assert_eq!(step(ready, Event::Bound(true)) >> 8, 0);
            let closed = step(ready, Event::Close);
            assert_eq!(closed >> 8, Effect::Release as i32);
            assert_eq!(step(closed, Event::Bound(true)) >> 8, 0);
            let finish = step(closed, Event::Released);
            assert_eq!(finish >> 8, Effect::Unbind as i32);
            assert_eq!(step(finish, Event::Released) >> 8, 0);
        }
    }

    #[test]
    fn only_live_bindings_are_unbound() {
        let bind = step(
            0,
            Event::Prepare {
                online: true,
                authorized: true,
                prompt_pending: false,
            },
        );
        let release = |x| step(step(x, Event::Close), Event::Released) >> 8;
        assert_eq!(release(bind), Effect::Unbind as i32);
        assert_eq!(release(step(bind, Event::Failed)), Effect::Finish as i32);
        assert_eq!(release(step(bind, Event::Lost)), Effect::Unbind as i32);
        assert_eq!(release(0), Effect::Finish as i32);
    }

    #[test]
    fn permission_return_never_reprompts_or_starts_twice() {
        assert_eq!(auto(false, true, true, true, true), Auto::Enable);
        assert_eq!(auto(false, true, true, true, false), Auto::OverlayDenied);
        assert_eq!(auto(false, false, true, true, true), Auto::Resume);
        assert_eq!(auto(false, false, true, false, true), Auto::Idle);
        assert_eq!(auto(true, false, false, false, true), Auto::MissingSensor);
        assert_eq!(auto(true, false, false, true, false), Auto::AskOverlay);
    }
}
