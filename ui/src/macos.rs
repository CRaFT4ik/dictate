use super::{EventLoopProxy, Message};
use global_hotkey::{hotkey::HotKey, GlobalHotKeyEvent, GlobalHotKeyManager};
use objc2_app_kit::{
    NSAlert, NSAlertFirstButtonReturn, NSAlertSecondButtonReturn, NSCellImagePosition, NSEvent,
    NSEventModifierFlags, NSImage, NSWindow, NSWindowButton,
};
use objc2_foundation::{MainThreadMarker, NSString, NSUserDefaults};
use std::io;
use std::path::{Path, PathBuf};
use std::process::Command;
use tray_icon::{
    menu::{
        accelerator::{Accelerator, Code, Modifiers},
        Menu, MenuEvent, MenuItem, PredefinedMenuItem as Native, Submenu,
    },
    TrayIcon, TrayIconBuilder,
};

pub struct Menus {
    _main: Menu,
    tray: TrayIcon,
    show: MenuItem,
    settings: MenuItem,
    quit: MenuItem,
    edit: Submenu,
    window: Submenu,
}

impl Menus {
    pub fn update(&self, state: &serde_json::Value) {
        let english = state["config"]["locale"]
            .as_str()
            .map(|language| language == "en")
            .unwrap_or_else(|| std::env::var("DICTATE_UI_LANG").as_deref() == Ok("en"));
        self.show.set_text(if english {
            "Show Dictate"
        } else {
            "Открыть Dictate"
        });
        self.settings.set_text(if english {
            "Settings…"
        } else {
            "Настройки…"
        });
        self.quit.set_text(if english {
            "Quit Dictate"
        } else {
            "Завершить Dictate"
        });
        self.edit.set_text(if english { "Edit" } else { "Правка" });
        self.window
            .set_text(if english { "Window" } else { "Окно" });
        let mode = state["mode"].as_str();
        self.settings
            .set_enabled(matches!(mode, Some("setup" | "ready" | "error")));
        self.tray.set_title(Some(match mode {
            Some("recording") => "●",
            Some("processing") => "…",
            _ => "",
        }));
    }
}

pub fn menus(proxy: EventLoopProxy<Message>) -> Result<Menus, Box<dyn std::error::Error>> {
    let show = MenuItem::new("Show Dictate", true, None);
    let settings = MenuItem::new(
        "Settings…",
        true,
        Some(Accelerator::new(Some(Modifiers::SUPER), Code::Comma)),
    );
    let quit = MenuItem::new(
        "Quit Dictate",
        true,
        Some(Accelerator::new(Some(Modifiers::SUPER), Code::KeyQ)),
    );
    let app = Submenu::with_items(
        "Dictate",
        true,
        &[
            &settings,
            &Native::separator(),
            &Native::hide(None),
            &Native::hide_others(None),
            &Native::show_all(None),
            &Native::separator(),
            &quit,
        ],
    )?;
    let edit = Submenu::with_items(
        "Edit",
        true,
        &[
            &Native::undo(None),
            &Native::redo(None),
            &Native::separator(),
            &Native::cut(None),
            &Native::copy(None),
            &Native::paste(None),
            &Native::select_all(None),
        ],
    )?;
    let window = Submenu::with_items(
        "Window",
        true,
        &[&Native::minimize(None), &Native::close_window(None), &show],
    )?;
    let main = Menu::with_items(&[&app, &edit, &window])?;
    main.init_for_nsapp();
    let status = Menu::with_items(&[&show, &settings, &Native::separator(), &quit])?;
    let quit_id = quit.id().clone();
    let settings_id = settings.id().clone();
    MenuEvent::set_event_handler(Some(move |event: MenuEvent| {
        let message = if event.id == quit_id {
            Message::Quit
        } else if event.id == settings_id {
            Message::Settings
        } else {
            Message::Show
        };
        let _ = proxy.send_event(message);
    }));

    let tray = TrayIconBuilder::new()
        .with_tooltip("Dictate")
        .with_menu(Box::new(status))
        .build()?;
    let mtm = MainThreadMarker::new().expect("menu bar runs on the main thread");
    let item = tray.ns_status_item().ok_or("Missing Dictate status item")?;
    item.setAutosaveName(Some(&NSString::from_str("Dictate")));
    let button = item.button(mtm).ok_or("Missing Dictate status button")?;
    let symbol = NSImage::imageWithSystemSymbolName_accessibilityDescription(
        &NSString::from_str("waveform"),
        Some(&NSString::from_str("Dictate")),
    )
    .ok_or("Missing waveform symbol")?;
    button.setImage(Some(&symbol));
    button.setImagePosition(NSCellImagePosition::ImageLeft);
    let menus = Menus {
        _main: main,
        tray,
        show,
        settings,
        quit,
        edit,
        window,
    };
    menus.update(&serde_json::Value::Null);
    Ok(menus)
}

pub fn configure_minimize(window: &tao::window::Window) {
    use tao::platform::macos::WindowExtMacOS;
    // SAFETY: tao owns this NSWindow and its standard button on the main thread.
    // orderOut: hides it immediately without creating a minimized Dock tile.
    unsafe {
        let native = &*window.ns_window().cast::<NSWindow>();
        if let Some(button) = native.standardWindowButton(NSWindowButton::MiniaturizeButton) {
            button.setTarget(Some(native));
            button.setAction(Some(objc2::sel!(orderOut:)));
        }
    }
}

pub enum CloseAction {
    Hide,
    Quit,
    Cancel,
}

pub fn close_action(state: &serde_json::Value) -> CloseAction {
    let defaults = NSUserDefaults::standardUserDefaults();
    let key = NSString::from_str("DictateCloseAction");
    if !NSEvent::modifierFlags_class().contains(NSEventModifierFlags::Option) {
        match defaults.integerForKey(&key) {
            1 => return CloseAction::Hide,
            2 => return CloseAction::Quit,
            _ => {}
        }
    }
    let english = state["config"]["locale"].as_str() == Some("en");
    let label = |ru: &str, en: &str| NSString::from_str(if english { en } else { ru });
    let alert = NSAlert::new(MainThreadMarker::new().expect("close on main thread"));
    alert.setMessageText(&label("Закрыть Dictate?", "Close Dictate?"));
    alert.setInformativeText(&label(
        "Если свернуть окно, диктовка по горячей клавише продолжит работать. Чтобы изменить выбор, удерживайте ⌥ при закрытии.",
        "If you hide the window, the dictation shortcut stays active. Hold ⌥ while closing to choose again.",
    ));
    alert.addButtonWithTitle(&label("Свернуть в трей", "Hide in Menu Bar"));
    alert.addButtonWithTitle(&label("Выйти", "Quit"));
    alert
        .addButtonWithTitle(&label("Отмена", "Cancel"))
        .setKeyEquivalent(&NSString::from_str("\u{1b}"));
    alert.setShowsSuppressionButton(true);
    let remember = alert.suppressionButton();
    if let Some(button) = &remember {
        button.setTitle(&label("Запомнить выбор", "Remember my choice"));
    }
    let response = alert.runModal();
    let (choice, action) = if response == NSAlertFirstButtonReturn {
        (1, CloseAction::Hide)
    } else if response == NSAlertSecondButtonReturn {
        (2, CloseAction::Quit)
    } else {
        return CloseAction::Cancel;
    };
    let persist = remember.is_some_and(|button| button.state() == 1);
    defaults.setInteger_forKey(if persist { choice } else { 0 }, &key);
    action
}

fn unpack(resources: &Path, home: &Path) -> io::Result<PathBuf> {
    let id = std::fs::read_to_string(resources.join("runtime-id"))?;
    let runtime = home.join(format!("python-{id}"));
    let python = runtime.join("bin/python3.12");
    if !python.is_file() {
        std::fs::create_dir_all(home)?;
        let stage = home.join(format!(".unpack-{}", std::process::id()));
        std::fs::create_dir(&stage)?;
        let result = Command::new("/usr/bin/tar")
            .arg("-xzf")
            .arg(resources.join("python.tar.gz"))
            .arg("-C")
            .arg(&stage)
            .status();
        if result.is_ok_and(|s| s.success()) && stage.join("bin/python3.12").is_file() {
            if let Err(err) = std::fs::rename(&stage, &runtime) {
                let _ = std::fs::remove_dir_all(&stage);
                if !python.is_file() {
                    return Err(err);
                }
            }
        } else {
            let _ = std::fs::remove_dir_all(&stage);
            return Err(io::Error::other("Could not unpack Dictate Python"));
        }
    }
    Ok(python)
}

pub fn relaunch() -> io::Result<()> {
    let executable = std::env::current_exe()?;
    let bundle = executable
        .ancestors()
        .nth(3)
        .filter(|path| path.extension().is_some_and(|ext| ext == "app"))
        .ok_or_else(|| io::Error::other("Missing Dictate.app"))?;
    // LaunchServices would otherwise just focus the current instance.
    let status = Command::new("/usr/bin/open")
        .arg("-n")
        .arg(bundle)
        .status()?;
    if !status.success() {
        return Err(io::Error::other("LaunchServices could not reopen Dictate"));
    }
    Ok(())
}

pub fn bundled_worker() -> io::Result<Option<(Command, std::fs::File)>> {
    let executable = std::env::current_exe()?;
    let Some(contents) = executable.ancestors().nth(2) else {
        return Ok(None);
    };
    if !contents.join("Resources/runtime-id").is_file() {
        return Ok(None);
    }
    let resources = contents.join("Resources");
    let home = match std::env::var_os("DICTATE_HOME") {
        Some(path) => PathBuf::from(path),
        None => std::env::home_dir()
            .ok_or_else(|| io::Error::other("Missing home directory"))?
            .join("Library/Application Support/Dictate"),
    };
    // Serialize extraction and spawn with the worker's old-runtime cleanup.
    // Once spawned, the interpreter is visible in the process list.
    std::fs::create_dir_all(&home)?;
    let startup_lock = std::fs::File::options()
        .create(true)
        .append(true)
        .open(home.join(".runtime.lock"))?;
    startup_lock.lock()?;
    let mut command = Command::new(unpack(&resources, &home)?);
    // Keep the installation marker and recovery under the startup lock.
    if !std::env::args_os().any(|arg| arg == "--smoke-test") {
        if let Err(err) = crate::macos_install::prepare(&home, &executable) {
            eprintln!("Dictate access recovery: {err}");
        }
    }
    command
        .env("DICTATE_HOME", &home)
        .current_dir(&home)
        .args(["-I", "-B"])
        .arg(resources.join("worker.py"))
        .args(std::env::args_os().skip(1));
    Ok(Some((command, startup_lock)))
}

pub struct Shortcut {
    manager: GlobalHotKeyManager,
    active: Option<HotKey>,
}

impl Shortcut {
    pub fn new(proxy: EventLoopProxy<Message>) -> global_hotkey::Result<Self> {
        let manager = GlobalHotKeyManager::new()?;
        GlobalHotKeyEvent::set_event_handler(Some(move |event| {
            let _ = proxy.send_event(Message::Shortcut(event));
        }));
        Ok(Self {
            manager,
            active: None,
        })
    }

    pub fn matches(&self, id: u32) -> bool {
        self.active.is_some_and(|key| key.id() == id)
    }

    pub fn set(&mut self, keys: &serde_json::Value) -> Result<(), &'static str> {
        let next = registered_key(keys)?;
        if self.active == next {
            return Ok(());
        }
        if let Some(old) = self.active {
            self.manager
                .unregister(old)
                .map_err(|_| "shortcutUnavailable")?;
            self.active = None;
        }
        if let Some(key) = next {
            self.manager
                .register(key)
                .map_err(|_| "shortcutUnavailable")?;
            self.active = Some(key);
        }
        Ok(())
    }
}

fn registered_key(keys: &serde_json::Value) -> Result<Option<HotKey>, &'static str> {
    let Some(keys) = keys.as_array() else {
        return Ok(None);
    };
    let mut parts = Vec::new();
    let mut primary = None;
    let mut mouse = false;
    for item in keys {
        let name = item["key"].as_str().ok_or("invalidShortcut")?;
        match name {
            "cmd" | "shift" | "ctrl" | "alt" => parts.push(name),
            "right" | "middle" | "x1" | "x2" if item["type"] == "mouse" => mouse = true,
            _ if primary.is_none() && item["type"] == "keyboard" => primary = Some(name),
            _ => return Err("invalidShortcut"),
        }
    }
    // AppKit provides current button and modifier state without an event tap.
    let Some(key) = primary else { return Ok(None) };
    let function_key = key
        .strip_prefix('f')
        .and_then(|n| n.parse::<u8>().ok())
        .is_some_and(|n| (1..=20).contains(&n));
    let regular_key = matches!(key, "space" | "enter" | "backspace" | "tab")
        || (key.len() == 1 && key.as_bytes()[0].is_ascii_alphanumeric());
    if parts == ["cmd"] && matches!(key, "v" | "q" | "w") {
        return Err("shortcutUnavailable");
    }
    if mouse || !function_key && (!regular_key || parts.is_empty() || parts == ["shift"]) {
        return Err("invalidShortcut");
    }
    parts.push(key);
    parts
        .join("+")
        .parse()
        .map(Some)
        .map_err(|_| "invalidShortcut")
}
