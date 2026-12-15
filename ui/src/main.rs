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

#[cfg_attr(not(windows), allow(dead_code))]
#[derive(Debug)]
enum Message {
    Worker(Value),
    Command(String),
    Exited,
    Toggle,
    Show,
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

#[cfg(windows)]
fn tray(proxy: EventLoopProxy<Message>) -> Result<tray_icon::TrayIcon, Box<dyn std::error::Error>> {
    use tray_icon::{
        menu::{Menu, MenuEvent, MenuItem},
        MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent,
    };
    let (data, w, h) = image();
    let menu = Menu::new();
    let toggle = MenuItem::new("Dictate", true, None);
    let quit = MenuItem::new(
        if std::env::var("DICTATE_UI_LANG").as_deref() == Ok("en") {
            "Exit"
        } else {
            "Выход"
        },
        true,
        None,
    );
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
    Ok(TrayIconBuilder::new()
        .with_tooltip("Dictate")
        .with_menu_on_left_click(false)
        .with_menu(Box::new(menu))
        .with_icon(tray_icon::Icon::from_rgba(data, w, h)?)
        .build()?)
}

fn start_worker(proxy: EventLoopProxy<Message>) -> std::io::Result<Child> {
    let mut args = std::env::args_os().skip(1);
    let mut cmd = Command::new(args.next().expect("Python interpreter"));
    cmd.args(args)
        .arg("--worker")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped());
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x08000000);
    }
    let mut child = cmd.spawn()?;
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
        .with_navigation_handler(|url| url == "about:blank" || url.starts_with("data:text/html"))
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

fn hide(window: &Window, view: &mut Option<WebView>, worker: &mut Child) {
    window.set_visible(false);
    view.take();
    if let Some(input) = worker.stdin.as_mut() {
        let _ = writeln!(input, "{}", json!({"action":"hide"}));
    }
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let events = EventLoopBuilder::<Message>::with_user_event().build();
    let proxy = events.create_proxy();
    let hidden = std::env::args().any(|a| a == "--tray");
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
    let can_hide = false;
    let mut view = None;
    let mut worker = start_worker(proxy.clone())?;
    let mut state = json!({"event":"waiting"});
    if !can_hide || !hidden {
        proxy.send_event(Message::Show).unwrap();
    }
    let handle_event = move |event: Event<Message>,
                             _: &tao::event_loop::EventLoopWindowTarget<Message>,
                             flow: &mut ControlFlow| {
        *flow = ControlFlow::Wait;
        #[cfg(windows)]
        let _keep_alive = &tray;
        match event {
            Event::UserEvent(Message::Toggle)
                if view.is_some() && can_hide && window.is_visible() =>
            {
                hide(&window, &mut view, &mut worker);
            }
            Event::UserEvent(Message::Toggle | Message::Show) => {
                // WebView2 rejects the zero-size client area of a minimized HWND.
                window.set_minimized(false);
                window.set_visible(true);
                if view.is_none() {
                    match create_view(&window, proxy.clone()) {
                        Ok(web) => view = Some(web),
                        Err(err) => {
                            eprintln!("WebView: {err}");
                            let _ = worker.kill();
                            let _ = worker.wait();
                            std::process::exit(12);
                        }
                    }
                }
                window.set_focus();
            }
            Event::UserEvent(Message::Worker(value)) => {
                if value["event"] == "state" || value["event"] == "fatal" {
                    state = value.clone();
                    if view.is_none()
                        && (value["mode"] == "setup"
                            || value["mode"] == "error"
                            || value["event"] == "fatal")
                    {
                        let _ = proxy.send_event(Message::Show);
                    }
                }
                deliver(&view, &value);
            }
            Event::UserEvent(Message::Command(line)) => {
                if let Ok(cmd) = serde_json::from_str::<Value>(&line) {
                    if cmd["action"] == "sync" {
                        deliver(&view, &state);
                    } else if cmd["action"] == "quit" {
                        *flow = ControlFlow::Exit;
                    } else {
                        let _ = writeln!(worker.stdin.as_mut().unwrap(), "{cmd}");
                    }
                }
            }
            Event::UserEvent(Message::Exited) => {
                if state["event"] != "fatal" {
                    state = json!({"event":"fatal","message":"Dictate worker stopped. Restart Dictate."});
                    deliver(&view, &state);
                    if view.is_none() {
                        let _ = proxy.send_event(Message::Show);
                    }
                }
            }
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            }
            | Event::UserEvent(Message::Quit) => *flow = ControlFlow::Exit,
            Event::MainEventsCleared if can_hide && view.is_some() && window.is_minimized() => {
                hide(&window, &mut view, &mut worker);
            }
            Event::LoopDestroyed => {
                drop(worker.stdin.take());
                let _ = worker.kill();
                let _ = worker.wait();
            }
            _ => {}
        }
    };
    events.run(handle_event);
}
