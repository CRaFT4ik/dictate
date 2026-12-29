#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]
use base64::{engine::general_purpose::STANDARD, Engine};

use serde_json::{json, Value};
use std::io::{BufRead, BufReader, Cursor, Write};
use std::process::{Child, Command, Stdio};
use std::thread;
use tao::{
    dpi::LogicalSize,
    event::{Event, WindowEvent},
    event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy},
    window::{Icon, Window, WindowBuilder},
};
use wry::{WebView, WebViewBuilder};

#[cfg(target_os = "macos")]
mod macos;
#[cfg(target_os = "macos")]
mod macos_install;
#[cfg(target_os = "macos")]
mod macos_paste;
#[cfg(any(target_os = "macos", test))]
mod paste_access;

#[cfg_attr(not(windows), allow(dead_code))]
#[derive(Debug)]
enum Message {
    Worker(Value),
    Command(String),
    Exited,
    Toggle,
    Show,
    #[cfg(target_os = "macos")]
    Settings,
    #[cfg(target_os = "macos")]
    Minimize,
    #[cfg(target_os = "macos")]
    Shortcut(global_hotkey::GlobalHotKeyEvent),
    #[cfg(target_os = "macos")]
    RestoreClipboard(isize),
    #[cfg(target_os = "macos")]
    AccessProbe(bool),
    Quit,
}

fn image() -> (Vec<u8>, u32, u32) {
    let dir = ico::IconDir::read(Cursor::new(include_bytes!(
        "../../platforms/windows/microphone.ico"
    )))
    .unwrap();
    let icon = dir
        .entries()
        .iter()
        .find(|e| e.width() == 64)
        .unwrap()
        .decode()
        .unwrap();
    (icon.rgba_data().to_vec(), icon.width(), icon.height())
}

#[cfg(any(windows, target_os = "macos"))]
mod menu_language;

#[cfg(windows)]
fn tray(proxy: EventLoopProxy<Message>) -> Result<
    (tray_icon::TrayIcon, tray_icon::menu::MenuItem),
    Box<dyn std::error::Error>,
> {
    use tray_icon::{
        menu::{Menu, MenuEvent, MenuItem},
        MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent,
    };
    let (data, w, h) = image();
    let menu = Menu::new();
    let toggle = MenuItem::new("Dictate", true, None);
    let quit = MenuItem::new(menu_language::labels(&Value::Null)("Выход", "Exit", "Чыгу"), true, None);
    menu.append_items(&[&toggle, &quit])?;
    let quit_id = quit.id().clone();
    let sender = proxy.clone();
    MenuEvent::set_event_handler(Some(move |event: MenuEvent| {
        let _ = sender.send_event(if event.id == quit_id {
            Message::Quit
        } else {
            Message::Toggle
        });
    }));
    TrayIconEvent::set_event_handler(Some(move |event| {
        if let TrayIconEvent::Click {
            button: MouseButton::Left,
            button_state: MouseButtonState::Up,
            ..
        } = event
        {
            let _ = proxy.send_event(Message::Toggle);
        }
    }));
    let icon = TrayIconBuilder::new()
        .with_tooltip("Dictate")
        .with_menu_on_left_click(false)
        .with_menu(Box::new(menu))
        .with_icon(tray_icon::Icon::from_rgba(data, w, h)?)
        .build()?;
    Ok((icon, quit))
}

fn worker_command() -> std::io::Result<(Command, Option<std::fs::File>)> {
    #[cfg(target_os = "macos")]
    if let Some((cmd, lock)) = macos::bundled_worker()? {
        return Ok((cmd, Some(lock)));
    }
    let mut args = std::env::args_os().skip(1);
    let mut cmd = Command::new(args.next().expect("Python interpreter"));
    cmd.args(args);
    Ok((cmd, None))
}

fn start_worker(proxy: EventLoopProxy<Message>) -> std::io::Result<Child> {
    let (mut cmd, startup_lock) = worker_command()?;
    cmd.env("DICTATE_BUILD", option_env!("DICTATE_BUILD").unwrap_or("0"));
    cmd.arg("--worker")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x08000000);
    }
    let mut child = cmd.spawn()?;
    drop(startup_lock);
    let stdout = child.stdout.take().unwrap();
    thread::spawn(move || {
        for line in BufReader::new(stdout).split(b'\n').map_while(Result::ok) {
            if let Some(bytes) = line.strip_prefix(b"@dictate ") {
                if let Ok(value) = serde_json::from_slice(bytes) {
                    if proxy.send_event(Message::Worker(value)).is_err() {
                        break;
                    }
                }
            }
        }
        let _ = proxy.send_event(Message::Exited);
    });
    Ok(child)
}

const WEBSITE: &str = "https://eldar.tv/";

fn open_website() {
    #[cfg(windows)]
    {
        use std::ptr::{null, null_mut};
        use windows_sys::Win32::UI::{Shell::ShellExecuteW, WindowsAndMessaging::SW_SHOWNORMAL};
        let url: Vec<u16> = WEBSITE.encode_utf16().chain([0]).collect();
        // SAFETY: the URL is NUL-terminated and remains alive for the call.
        let result = unsafe {
            ShellExecuteW(
                null_mut(),
                null(),
                url.as_ptr(),
                null(),
                null(),
                SW_SHOWNORMAL,
            )
        };
        if result as isize <= 32 {
            eprintln!("Could not open {WEBSITE}");
        }
    }
    #[cfg(not(windows))]
    thread::spawn(|| {
        let opener = if cfg!(target_os = "macos") {
            "/usr/bin/open"
        } else {
            "xdg-open"
        };
        if !Command::new(opener)
            .arg(WEBSITE)
            .status()
            .is_ok_and(|s| s.success())
        {
            eprintln!("Could not open {WEBSITE}");
        }
    });
}

fn create_view(window: &Window, proxy: EventLoopProxy<Message>) -> wry::Result<WebView> {
    let page = include_str!("index.html")
        .replace("/*STYLE*/", include_str!("style.css"))
        .replace("/*SCRIPT*/", include_str!("app.js"))
        .replace(
            "FONT_LATIN",
            &STANDARD.encode(include_bytes!("../fonts/manrope-latin-wght-normal.woff2")),
        )
        .replace(
            "FONT_CYRILLIC",
            &STANDARD.encode(include_bytes!(
                "../fonts/manrope-cyrillic-wght-normal.woff2"
            )),
        );
    let builder = WebViewBuilder::new()
        .with_incognito(true)
        .with_html(page)
        .with_devtools(false)
        .with_navigation_handler(|url| {
            if url == WEBSITE {
                open_website();
                return false;
            }
            url == "about:blank" || url.starts_with("data:text/html")
        })
        .with_ipc_handler(move |request| {
            let _ = proxy.send_event(Message::Command(request.body().to_owned()));
        });
    #[cfg(target_os = "linux")]
    {
        use tao::platform::unix::WindowExtUnix;
        use wry::WebViewBuilderExtUnix;
        builder.build_gtk(window.default_vbox().unwrap())
    }
    #[cfg(not(target_os = "linux"))]
    builder.build(window)
}

fn deliver(view: &Option<WebView>, value: &Value) {
    if let Some(web) = view {
        if let Err(err) = web.evaluate_script(&format!("window.receive?.({value})")) {
            eprintln!("UI delivery failed: {err}");
        }
    }
}

// One model and one global shortcut listener per Windows login session.
#[cfg(windows)]
fn primary(proxy: EventLoopProxy<Message>, hidden: bool) -> std::io::Result<bool> {
    use windows_sys::Win32::{
        Foundation::{CloseHandle, GetLastError, ERROR_ALREADY_EXISTS, WAIT_OBJECT_0},
        System::Threading::{CreateEventW, SetEvent, WaitForSingleObject, INFINITE},
    };
    let name: Vec<_> = "Local\\Dictate.Desktop.Show\0".encode_utf16().collect();
    let handle = unsafe { CreateEventW(std::ptr::null(), 0, 0, name.as_ptr()) };
    if handle.is_null() {
        return Err(std::io::Error::last_os_error());
    }
    if unsafe { GetLastError() } == ERROR_ALREADY_EXISTS {
        unsafe {
            if !hidden {
                SetEvent(handle);
            }
            CloseHandle(handle);
        }
        return Ok(false);
    }
    let raw = handle as usize;
    thread::spawn(move || {
        let handle = raw as *mut std::ffi::c_void;
        while unsafe { WaitForSingleObject(handle, INFINITE) } == WAIT_OBJECT_0 {
            if proxy.send_event(Message::Show).is_err() {
                break;
            }
        }
        unsafe {
            CloseHandle(handle);
        }
    });
    Ok(true)
}

fn hide(window: &Window, view: &mut Option<WebView>, worker: &mut Option<Child>) {
    window.set_visible(false);
    view.take();
    if let Some(input) = worker.as_mut().and_then(|child| child.stdin.as_mut()) {
        let _ = writeln!(input, "{}", json!({"action":"hide"}));
    }
}

fn stop_worker(worker: &mut Option<Child>) {
    if let Some(mut child) = worker.take() {
        drop(child.stdin.take());
        let _ = child.kill();
        let _ = child.wait();
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    #[cfg(target_os = "macos")]
    if std::env::args().nth(1).as_deref() == Some("--check-paste-events") {
        use objc2_core_graphics::{CGEvent, CGEventFlags};
        let mut count = 0;
        macos_paste::with_command_v(|event| {
            assert!(CGEvent::flags(Some(event)).contains(CGEventFlags::MaskCommand));
            count += 1;
        })?;
        assert_eq!(count, 2);
        return Ok(());
    }
    #[cfg(target_os = "macos")]
    if std::env::args().nth(1).as_deref() == Some("--check-paste-access") {
        std::process::exit(if macos_paste::allowed() { 0 } else { 1 });
    }
    #[cfg(target_os = "macos")]
    if std::env::args().any(|arg| arg == "--smoke-test") {
        let (mut cmd, startup_lock) = worker_command()?;
        let mut child = cmd.spawn()?;
        drop(startup_lock);
        let status = child.wait()?;
        std::process::exit(status.code().unwrap_or(1));
    }
    let events = EventLoopBuilder::<Message>::with_user_event().build();
    let hidden = std::env::args().any(|a| a == "--tray");
    #[cfg(target_os = "macos")]
    let events = {
        use tao::platform::macos::{ActivationPolicy, EventLoopExtMacOS};
        let mut events = events;
        events.set_activation_policy(ActivationPolicy::Accessory);
        events.set_activate_ignoring_other_apps(!hidden);
        events
    };
    let proxy = events.create_proxy();
    #[cfg(windows)]
    if !primary(proxy.clone(), hidden)? {
        return Ok(());
    }
    let (data, w, h) = image();
    let window = WindowBuilder::new()
        .with_title("Dictate")
        .with_inner_size(LogicalSize::new(740., 760.))
        .with_min_inner_size(LogicalSize::new(490., 540.))
        .with_window_icon(Some(Icon::from_rgba(data, w, h)?))
        .with_visible(false)
        .build(&events)?;
    #[cfg(windows)]
    let tray = tray(proxy.clone());
    #[cfg(windows)]
    let can_hide = tray.is_ok();
    #[cfg(not(windows))]
    let can_hide = cfg!(target_os = "macos");
    #[cfg(target_os = "macos")]
    let menus = macos::menus(&window, proxy.clone())?;
    #[cfg(target_os = "macos")]
    let mut shortcut = macos::Shortcut::new(proxy.clone())?;
    #[cfg(target_os = "macos")]
    let mut open_settings = false;
    let mut view = None;
    let mut worker = match start_worker(proxy.clone()) {
        Ok(child) => Some(child),
        #[cfg(target_os = "macos")]
        Err(err) => {
            proxy.send_event(Message::Worker(json!({
                "event": "fatal", "message": format!("Dictate: {err}")
            })))?;
            None
        }
        #[cfg(not(target_os = "macos"))]
        Err(err) => return Err(err.into()),
    };
    #[cfg(target_os = "macos")]
    let mut clipboard: Option<macos_paste::Clipboard> = None;
    #[cfg(target_os = "macos")]
    let mut paste_target = None;
    #[cfg(target_os = "macos")]
    let mut paste_error = None;
    #[cfg(target_os = "macos")]
    let mut probing = false;
    let mut state = json!({"event":"waiting"});
    if !hidden || !can_hide {
        proxy.send_event(Message::Show).unwrap();
    }
    let handle_event = move |event: Event<Message>,
                             _: &tao::event_loop::EventLoopWindowTarget<Message>,
                             flow: &mut ControlFlow| {
        *flow = ControlFlow::Wait;
        #[cfg(windows)]
        let _keep_alive = &tray;
        match event {
            #[cfg(target_os = "macos")]
            Event::Reopen { .. } => {
                let _ = proxy.send_event(Message::Show);
            }
            #[cfg(target_os = "macos")]
            Event::UserEvent(Message::Settings) => {
                open_settings = true;
                let _ = proxy.send_event(Message::Show);
            }
            #[cfg(target_os = "macos")]
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => match macos::close_action(&state) {
                macos::CloseAction::Hide => hide(&window, &mut view, &mut worker),
                macos::CloseAction::Quit => *flow = ControlFlow::Exit,
                macos::CloseAction::Cancel => {}
            },
            #[cfg(target_os = "macos")]
            Event::UserEvent(Message::Minimize) if view.is_some() => {
                hide(&window, &mut view, &mut worker);
            }
            Event::UserEvent(Message::Toggle)
                if view.is_some() && can_hide && window.is_visible() =>
            {
                hide(&window, &mut view, &mut worker);
            }
            Event::UserEvent(Message::Toggle | Message::Show) => {
                // WebView2 rejects the zero-size client area of a minimized HWND.
                window.set_minimized(false);
                #[cfg(target_os = "macos")]
                macos::show(&window);
                #[cfg(not(target_os = "macos"))]
                window.set_visible(true);
                if view.is_none() {
                    match create_view(&window, proxy.clone()) {
                        Ok(web) => view = Some(web),
                        Err(err) => {
                            eprintln!("WebView: {err}");
                            stop_worker(&mut worker);
                            std::process::exit(12);
                        }
                    }
                }
                window.set_focus();
                #[cfg(target_os = "macos")]
                if open_settings {
                    deliver(&view, &json!({"event":"settings"}));
                }
            }
            #[cfg(target_os = "macos")]
            Event::UserEvent(Message::Shortcut(event)) => {
                if shortcut.matches(event.id()) {
                    if let Some(input) = worker.as_mut().and_then(|child| child.stdin.as_mut()) {
                        let down = event.state() == global_hotkey::HotKeyState::Pressed;
                        let _ = writeln!(input, "{}", json!({"action":"shortcut", "down":down}));
                    }
                }
            }
            #[cfg(target_os = "macos")]
            Event::UserEvent(Message::RestoreClipboard(change)) => {
                if clipboard.as_ref().is_some_and(|old| old.change == change) {
                    clipboard = None;
                }
            }
            #[cfg(target_os = "macos")]
            Event::UserEvent(Message::AccessProbe(restart)) => {
                probing = false;
                let notice = macos_paste::notice(restart);
                if state["event"] == "state" && state["permission"] != notice {
                    state["permission"] = json!(notice);
                    deliver(&view, &state);
                }
            }
            #[cfg(target_os = "macos")]
            Event::UserEvent(Message::Worker(value)) if value["event"] == "paste" => {
                if state["mode"] != "processing" || state["byKey"] != true {
                    return;
                }
                drop(clipboard.take());
                let result = match (value["text"].as_str(), paste_target.take()) {
                    (Some(text), Some(pid)) => macos_paste::paste(text, pid),
                    _ => Err("pasteTargetChanged"),
                };
                use macos_paste::Outcome;
                match result {
                    Ok(Outcome::Posted(saved)) => {
                        let change = saved.change;
                        clipboard = Some(saved);
                        let proxy = proxy.clone();
                        thread::spawn(move || {
                            // The receiving application reads the pasteboard asynchronously.
                            thread::sleep(std::time::Duration::from_secs(2));
                            let _ = proxy.send_event(Message::RestoreClipboard(change));
                        });
                    }
                    Ok(Outcome::Inserted) => {}
                    Ok(Outcome::Unsupported) => paste_error = Some("pasteUnsupported"),
                    Ok(Outcome::Copied) => deliver(&view, &json!({"event":"copied"})),
                    Err(reason) => paste_error = Some(reason),
                }
            }
            Event::UserEvent(Message::Worker(value)) if value["event"] == "quitForUpdate" => {
                stop_worker(&mut worker);
                *flow = ControlFlow::Exit;
            }
            Event::UserEvent(Message::Worker(value)) => {
                #[cfg(target_os = "macos")]
                let value = {
                    let mut value = value;
                    if value["event"] == "state" {
                        // Capture once, before recognition. Keep both focus checks
                        // on the same live AppKit run loop, even for modifier hotkeys.
                        if value["mode"] != "processing" {
                            paste_target = None;
                        } else if state["mode"] != "processing" && value["byKey"] == true {
                            paste_target = macos_paste::frontmost_pid();
                        }
                        value["permission"] =
                            json!(macos_paste::notice(state["permission"] == "pasteRestart"));
                        if let Some(reason) = paste_error.take() {
                            value["message"] = json!(reason);
                        }
                    }
                    if value["event"] == "state" || value["event"] == "fatal" {
                        let active = value["paused"] != true
                            && matches!(
                                value["mode"].as_str(),
                                Some("ready" | "recording" | "processing")
                            );
                        let keys = if active {
                            &value["config"]["keys"]
                        } else {
                            &Value::Null
                        };
                        if let Err(message) = shortcut.set(keys) {
                            value["shortcutError"] = json!(message);
                        }
                    }
                    value
                };
                if value["event"] == "state" || value["event"] == "fatal" {
                    #[cfg(target_os = "macos")]
                    menus.update(&value);
                    #[cfg(windows)]
                    if let Ok((_, quit)) = &tray {
                        quit.set_text(menu_language::labels(&value)("Выход", "Exit", "Чыгу"));
                    }
                    state = value.clone();
                    if view.is_none()
                        && (value["mode"] == "setup"
                            || value["mode"] == "error"
                            || value["shortcutError"].is_string()
                            || value["event"] == "fatal")
                    {
                        let _ = proxy.send_event(Message::Show);
                    }
                }
                if value["event"] == "appUpdate" && state["event"] == "state" {
                    state["appUpdate"] = value["update"].clone();
                }
                deliver(&view, &value);
            }
            Event::UserEvent(Message::Command(line)) => {
                if let Ok(cmd) = serde_json::from_str::<Value>(&line) {
                    #[cfg(target_os = "macos")]
                    if cmd["action"] == "refreshAccess" && state["event"] == "state" {
                        let notice = macos_paste::notice(state["permission"] == "pasteRestart");
                        if state["permission"] != notice {
                            state["permission"] = json!(notice);
                            deliver(&view, &state);
                        }
                        if !notice.is_empty() && cmd["probe"] == true && !probing {
                            probing = true;
                            let proxy = proxy.clone();
                            thread::spawn(move || {
                                let _ = proxy
                                    .send_event(Message::AccessProbe(macos_paste::after_restart()));
                            });
                        }
                        return;
                    }
                    #[cfg(target_os = "macos")]
                    if cmd["action"] == "save" {
                        match shortcut.set(&cmd["keys"]) {
                            Ok(()) => {
                                deliver(&view, &json!({"event":"shortcutAccepted"}));
                            }
                            Err(message) => {
                                deliver(&view, &json!({"event":"shortcutError","message":message}));
                                return;
                            }
                        }
                    }
                    #[cfg(target_os = "macos")]
                    if cmd["action"] == "requestAccess" {
                        // macOS owns the dialog and chooses the appropriate settings pane.
                        macos_paste::request_accessibility();
                        return;
                    }
                    #[cfg(target_os = "macos")]
                    if cmd["action"] == "showLogs" {
                        if let Some(home) = std::env::home_dir() {
                            let path = home.join("Library/Logs/Dictate/Dictate.log");
                            let mut open = Command::new("/usr/bin/open");
                            if path.is_file() {
                                open.arg("-R").arg(path);
                            } else {
                                open.arg(home.join("Library/Logs"));
                            }
                            if let Err(err) = open.status() {
                                eprintln!("Could not reveal Dictate log: {err}");
                            }
                        }
                        return;
                    }
                    #[cfg(target_os = "macos")]
                    if cmd["action"] == "openMicrophone" {
                        let url = "x-apple.systempreferences:com.apple.preference.security?Privacy_Microphone";
                        if let Err(err) = Command::new("/usr/bin/open").arg(url).status() {
                            eprintln!("Could not open System Settings: {err}");
                        }
                        return;
                    }
                    #[cfg(target_os = "macos")]
                    if cmd["action"] == "restart"
                        && (state["event"] == "fatal" || state["permission"] == "pasteRestart")
                    {
                        match macos::relaunch() {
                            Ok(()) => {
                                stop_worker(&mut worker);
                                *flow = ControlFlow::Exit;
                            }
                            Err(err) => {
                                eprintln!("Restart failed: {err}");
                                deliver(&view, &json!({"event": "restartFailed"}));
                            }
                        }
                        return;
                    }
                    if cmd["action"] == "sync" {
                        deliver(&view, &state);
                        #[cfg(target_os = "macos")]
                        if open_settings {
                            deliver(&view, &json!({"event":"settings"}));
                        }
                    } else if cmd["action"] == "settingsShown" {
                        #[cfg(target_os = "macos")]
                        {
                            open_settings = false;
                        }
                    } else if cmd["action"] == "quit" {
                        *flow = ControlFlow::Exit;
                    } else if let Some(input) =
                        worker.as_mut().and_then(|child| child.stdin.as_mut())
                    {
                        let _ = writeln!(input, "{cmd}");
                    }
                }
            }
            Event::UserEvent(Message::Exited) => {
                if state["event"] != "fatal" {
                    state = json!({"event":"fatal","message":"Dictate worker stopped. Restart Dictate."});
                    #[cfg(target_os = "macos")]
                    menus.update(&state);
                    deliver(&view, &state);
                    if view.is_none() {
                        let _ = proxy.send_event(Message::Show);
                    }
                }
            }
            #[cfg(not(target_os = "macos"))]
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => *flow = ControlFlow::Exit,
            Event::UserEvent(Message::Quit) => *flow = ControlFlow::Exit,
            Event::MainEventsCleared if can_hide && view.is_some() && window.is_minimized() => {
                hide(&window, &mut view, &mut worker);
            }
            Event::LoopDestroyed => {
                stop_worker(&mut worker);
            }
            _ => {}
        }
    };
    events.run(handle_event);
}
