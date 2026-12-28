// Built as a Cargo example only on the disposable macOS runner. Use a real AppKit
// window and the same minimize action and close preference code as the client.
#![allow(dead_code)]
use objc2::msg_send;
use objc2_app_kit::{NSWindow, NSWindowButton};
use objc2_foundation::{NSString, NSUserDefaults};
use tao::{event_loop::{EventLoopBuilder, EventLoopProxy}, platform::macos::WindowExtMacOS, window::WindowBuilder};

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
        let red = native.standardWindowButton(NSWindowButton::CloseButton).unwrap();
        assert!(red.isEnabled());
    }
    for choice in [1, 2] {
        defaults.setInteger_forKey(choice, &key);
        let action = macos::close_action(&serde_json::Value::Null);
        assert!(matches!((choice, action), (1, macos::CloseAction::Hide) | (2, macos::CloseAction::Quit)));
    }
    defaults.setInteger_forKey(original, &key);
    println!("Minimize, restore and saved close decisions passed");
}
