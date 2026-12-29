//! One reducer per monitor. Java holds only the encoded value and actual window objects.
//! An asynchronous retirement keeps ownership until both displays have been returned.
use jni::{
    objects::JClass,
    sys::{jboolean, jint},
    JNIEnv,
};

#[repr(u8)]
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Phase {
    Idle,
    Probing,
    Shown,
    Retiring,
}

#[derive(Clone, Copy, Debug)]
struct Monitor {
    phase: Phase,
    hovering: bool,
    suppressed: bool,
    asleep: bool,
    stopped: bool,
}

#[derive(Clone, Copy, Debug)]
enum Event {
    Enter,
    Leave,
    Suppress,
    Sleep,
    Unlock,
    Probed,
    Retired,
    Destroy,
    AttachFailed,
}

#[repr(u8)]
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Action {
    None,
    Probe,
    CancelProbe,
    Show,
    Retire,
}

impl Monitor {
    fn decode(value: i32) -> Self {
        let phase = match value & 3 {
            1 => Phase::Probing,
            2 => Phase::Shown,
            3 => Phase::Retiring,
            _ => Phase::Idle,
        };
        Self {
            phase,
            hovering: value & 4 != 0,
            suppressed: value & 8 != 0,
            asleep: value & 16 != 0,
            stopped: value & 32 != 0,
        }
    }

    fn encode(self) -> i32 {
        self.phase as i32
            | (self.hovering as i32) << 2
            | (self.suppressed as i32) << 3
            | (self.asleep as i32) << 4
            | (self.stopped as i32) << 5
    }

    fn eligible(self, allowed: bool) -> bool {
        allowed && self.hovering && !self.stopped && !self.suppressed && !self.asleep
    }

    fn hide(&mut self) -> Action {
        match self.phase {
            Phase::Shown => {
                self.phase = Phase::Retiring;
                Action::Retire
            }
            Phase::Probing => {
                self.phase = Phase::Idle;
                Action::CancelProbe
            }
            _ => Action::None,
        }
    }

    fn step(&mut self, event: Event, allowed: bool) -> Action {
        if self.stopped && !matches!(event, Event::Retired) {
            return Action::None;
        }
        match event {
            Event::Leave => {
                self.hovering = false;
                self.suppressed = false;
                return self.hide();
            }
            Event::Suppress => {
                self.suppressed = true;
                return self.hide();
            }
            Event::Sleep => {
                self.asleep = true;
                self.hovering = false;
                return self.hide();
            }
            Event::Destroy => {
                self.stopped = true;
                return self.hide();
            }
            Event::Enter => {
                if self.hovering {
                    return Action::None;
                }
                self.hovering = true;
            }
            Event::Unlock => self.asleep = false,
            Event::Probed => {
                if self.phase != Phase::Probing {
                    return Action::None;
                }
                if self.eligible(allowed) {
                    self.phase = Phase::Shown;
                    return Action::Show;
                }
                self.phase = Phase::Idle;
                return Action::None;
            }
            Event::Retired => {
                if self.phase != Phase::Retiring {
                    return Action::None;
                }
                self.phase = Phase::Idle;
            }
            Event::AttachFailed => {
                if self.phase == Phase::Shown {
                    self.phase = Phase::Idle;
                }
                return Action::None;
            }
        }
        if self.phase == Phase::Idle && self.eligible(allowed) {
            self.phase = Phase::Probing;
            Action::Probe
        } else {
            Action::None
        }
    }
}

// Low byte is the next state. Return the effect in the high byte to avoid heap
// allocations and publish the state before Android can call back synchronously.
#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_OverlayNative_step(
    _: JNIEnv,
    _: JClass,
    state: jint,
    event: jint,
    allowed: jboolean,
) -> jint {
    let event = match event {
        1 => Event::Enter,
        2 => Event::Leave,
        3 => Event::Suppress,
        4 => Event::Sleep,
        5 => Event::Unlock,
        6 => Event::Probed,
        7 => Event::Retired,
        8 => Event::Destroy,
        9 => Event::AttachFailed,
        _ => return state & 0xff,
    };
    let mut monitor = Monitor::decode(state);
    let action = monitor.step(event, allowed != 0);
    monitor.encode() | (action as i32) << 8
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn no_overlapping_windows_on_rapid_reentry() {
        let mut m = Monitor::decode(0);
        for (event, action) in [
            (Event::Enter, Action::Probe),
            (Event::Enter, Action::None),
            (Event::Probed, Action::Show),
            (Event::Leave, Action::Retire),
            (Event::Enter, Action::None),
            (Event::Retired, Action::Probe),
            (Event::Retired, Action::None),
            (Event::Probed, Action::Show),
        ] {
            assert_eq!(m.step(event, true), action);
            m = Monitor::decode(m.encode());
        }
    }

    #[test]
    fn suppressed_until_outside_range_and_unlocked() {
        let mut m = Monitor::decode(0);
        assert_eq!(m.step(Event::Enter, true), Action::Probe);
        assert_eq!(m.step(Event::Suppress, true), Action::CancelProbe);
        assert_eq!(m.step(Event::Probed, true), Action::None);
        m.step(Event::Sleep, true);
        assert_eq!(m.step(Event::Unlock, true), Action::None);
        m.step(Event::Leave, false);
        assert_eq!(m.step(Event::Enter, true), Action::Probe);
        assert_eq!(m.step(Event::Probed, false), Action::None);
        assert_eq!(m.step(Event::Unlock, true), Action::Probe);
    }

    #[test]
    fn wake_waits_for_fresh_dwell_instead_of_reusing_stale_angle() {
        let mut m = Monitor::decode(0);
        assert_eq!(m.step(Event::Enter, true), Action::Probe);
        assert_eq!(m.step(Event::Probed, true), Action::Show);
        assert_eq!(m.step(Event::Sleep, false), Action::Retire);
        assert_eq!(m.step(Event::Unlock, true), Action::None);
        assert_eq!(m.step(Event::Retired, true), Action::None);
        assert_eq!(m.step(Event::Enter, true), Action::Probe);
    }

    #[test]
    fn retirement_does_not_resurrect_destroyed_monitor() {
        let mut m = Monitor::decode(0);
        for event in [Event::Enter, Event::Probed, Event::Sleep, Event::Destroy] {
            m.step(event, true);
        }
        assert_eq!(m.step(Event::Retired, true), Action::None);
        assert_eq!(m.step(Event::Unlock, true), Action::None);
        assert_eq!(m.phase, Phase::Idle);
    }
}
