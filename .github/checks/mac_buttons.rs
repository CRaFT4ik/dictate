// Built as a Cargo example only on the disposable macOS runner. Use a real AppKit
// window and the same minimize action and close preference code as the client.
#![allow(dead_code)]
use objc2::msg_send;
use objc2_app_kit::{NSWindow, NSWindowButton};
use objc2_foundation::{NSString, NSUserDefaults};
use tao::{event_loop::{EventLoopBuilder, EventLoopProxy}, platform::macos::WindowExtMacOS, window::WindowBuilder};

#[path = "../src/menu_language.rs"] mod menu_language;
#[path = "../src/macos.rs"] mod macos;
#[path = "../src/macos_install.rs"] mod macos_install;
#[path = "../src/macos_paste.rs"] mod macos_paste;
#[path = "../src/paste_access.rs"] mod paste_access;

#[derive(Debug)]
enum Message {
    Show, Quit, Settings, Shortcut(global_hotkey::GlobalHotKeyEvent),
}

fn main() {
    let events = EventLoopBuilder::<Message>::with_user_event().build();
    let window = WindowBuilder::new().with_visible(true).build(&events).unwrap();
    macos::configure_minimize(&window);
    let native = unsafe { &*window.ns_window().cast::<NSWindow>() };
    let defaults = NSUserDefaults::standardUserDefaults();
    let key = NSString::from_str("DictateCloseAction");
    let original = defaults.integerForKey(&key);
    unsafe {
        let yellow = native.standardWindowButton(NSWindowButton::MiniaturizeButton).unwrap();
        let _: () = msg_send![&*yellow, performClick: native];
        assert!(!native.isVisible() && !native.isMiniaturized());
        window.set_visible(true);
        assert!(native.isVisible());
    }

    use tao::event::{Event, WindowEvent};
    use tao::event_loop::ControlFlow;
    let mut choice = 1;
    let mut clicked = false;
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(12);
    events.run(move |event, _, flow| {
        assert!(std::time::Instant::now() < deadline, "Missing close event");
        *flow = ControlFlow::WaitUntil(deadline);
        match event {
            Event::MainEventsCleared if !clicked => {
                defaults.setInteger_forKey(choice, &key);
                clicked = true;
                unsafe {
                    let ns = &*window.ns_window().cast::<NSWindow>();
                    let red = ns.standardWindowButton(NSWindowButton::CloseButton).unwrap();
                    assert!(red.isEnabled());
                    let _: () = msg_send![&*red, performClick: ns];
                }
            }
            Event::WindowEvent { event: WindowEvent::CloseRequested, .. } => {
                match (choice, macos::close_action(&serde_json::Value::Null)) {
                    (1, macos::CloseAction::Hide) => {
                        window.set_visible(false);
                        assert!(!window.is_visible());
                        window.set_visible(true);
                        choice = 2;
                        clicked = false;
                    }
                    (2, macos::CloseAction::Quit) => {
                        defaults.setInteger_forKey(original, &key);
                        println!("Yellow button, restore and both red button actions passed");
                        *flow = ControlFlow::Exit;
                    }
                    _ => panic!("Unexpected close action"),
                }
            }
            _ => {}
        }
    });
}
