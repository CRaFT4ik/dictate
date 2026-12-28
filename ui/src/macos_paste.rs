use core_foundation::{
    array::CFArray,
    base::{CFType, CFTypeRef, TCFType},
    boolean::CFBoolean,
    dictionary::{CFDictionary, CFDictionaryRef},
    number::CFNumber,
    string::{CFString, CFStringRef},
};
use objc2::{rc::Retained, runtime::ProtocolObject};
use objc2_app_kit::{
    NSPasteboard, NSPasteboardItem, NSPasteboardTypeString, NSPasteboardWriting, NSWorkspace,
};
use objc2_core_graphics::{
    CGEvent, CGEventFlags, CGEventSource, CGEventSourceStateID, CGEventTapLocation,
    CGPreflightPostEventAccess,
};
use objc2_foundation::{NSArray, NSString};
use std::process::Command;

#[link(name = "ApplicationServices", kind = "framework")]
extern "C" {
    fn AXIsProcessTrusted() -> u8;
    static kAXTrustedCheckOptionPrompt: CFStringRef;
    fn AXIsProcessTrustedWithOptions(options: CFDictionaryRef) -> u8;
    fn AXUIElementCreateApplication(pid: i32) -> CFTypeRef;
    fn AXUIElementPerformAction(element: CFTypeRef, action: CFStringRef) -> i32;
    fn AXUIElementSetMessagingTimeout(element: CFTypeRef, seconds: f32) -> i32;
    fn AXUIElementCopyAttributeValue(
        element: CFTypeRef,
        key: CFStringRef,
        value: *mut CFTypeRef,
    ) -> i32;
    fn AXUIElementIsAttributeSettable(
        element: CFTypeRef,
        key: CFStringRef,
        writable: *mut u8,
    ) -> i32;
    fn AXUIElementSetAttributeValue(element: CFTypeRef, key: CFStringRef, value: CFTypeRef) -> i32;
}

use crate::paste_access::{route, Access};

fn access() -> Access {
    let post = CGPreflightPostEventAccess();
    // SAFETY: this non-prompting query takes no arguments.
    let trusted = unsafe { AXIsProcessTrusted() != 0 };
    route(post, trusted)
}

pub fn allowed() -> bool {
    access() != Access::CopyOnly
}

fn attribute(element: &CFType, name: &str) -> Result<CFType, i32> {
    let key = CFString::new(name);
    let mut value = std::ptr::null();
    // SAFETY: AX Copy returns a retained object on success.
    unsafe {
        let code = AXUIElementCopyAttributeValue(
            element.as_CFTypeRef(),
            key.as_concrete_TypeRef(),
            &mut value,
        );
        if code != 0 {
            return Err(code);
        }
        if value.is_null() {
            return Err(-25212);
        }
        Ok(CFType::wrap_under_create_rule(value))
    }
}

fn children(element: &CFType) -> Vec<CFType> {
    let Some(array) = attribute(element, "AXChildren")
        .ok()
        .and_then(|v| v.downcast_into::<CFArray>())
    else {
        return Vec::new();
    };
    // AXChildren is an array of AXUIElements. Retain them beyond the array lifetime.
    array
        .iter()
        .take(100)
        .map(|child| unsafe { CFType::wrap_under_get_rule(*child) })
        .collect()
}

fn label(element: &CFType, name: &str) -> String {
    attribute(element, name)
        .ok()
        .and_then(|v| v.downcast_into::<CFString>())
        .map(|s| s.to_string())
        .unwrap_or_default()
}

fn paste_item(app: &CFType) -> Option<CFType> {
    let deadline = std::time::Instant::now() + std::time::Duration::from_millis(500);
    let bar = attribute(app, "AXMenuBar").ok()?;
    let mut menus = children(&bar);
    // Inspect Edit first, then localized menus. Never traverse the document tree.
    for index in 0..menus.len() {
        if std::time::Instant::now() >= deadline {
            return None;
        }
        if matches!(label(&menus[index], "AXTitle").as_str(), "Edit" | "Правка") {
            menus.swap(0, index);
            break;
        }
    }
    for menu in menus {
        if std::time::Instant::now() >= deadline {
            return None;
        }
        for popup in children(&menu) {
            for item in children(&popup) {
                if std::time::Instant::now() >= deadline {
                    return None;
                }
                let key = label(&item, "AXMenuItemCmdChar");
                let modifiers = if key.eq_ignore_ascii_case("v") {
                    attribute(&item, "AXMenuItemCmdModifiers")
                        .ok()
                        .and_then(|v| v.downcast_into::<CFNumber>())
                        .and_then(|v| v.to_i32())
                } else {
                    None
                };
                if crate::paste_access::is_paste(&label(&item, "AXTitle"), &key, modifiers) {
                    return Some(item);
                }
            }
        }
    }
    None
}

// Only use AXSelectedText when no Paste command was found. An application
// can process an action even if its reply times out, so never send both.
fn insert_selected(text: &str, app: &CFType, pid: i64) -> Result<(), i32> {
    let field = attribute(app, "AXFocusedUIElement")?;
    let selection = CFString::new("AXSelectedText");
    let value = CFString::new(text);
    // SAFETY: the focused AX element and attribute/value outlive both calls.
    unsafe {
        let mut writable = 0;
        let status = AXUIElementIsAttributeSettable(
            field.as_CFTypeRef(),
            selection.as_concrete_TypeRef(),
            &mut writable,
        );
        if status != 0 {
            return Err(status);
        }
        if writable == 0 {
            return Err(-25205);
        }
        if !focused(pid) {
            return Err(-25202);
        }
        let status = AXUIElementSetAttributeValue(
            field.as_CFTypeRef(),
            selection.as_concrete_TypeRef(),
            value.as_CFTypeRef(),
        );
        if status == 0 {
            Ok(())
        } else {
            Err(status)
        }
    }
}

// Only invoked on an explicit click. The prompt is asynchronous, so leave
// subsequent permission checks to the window focus and polling handlers.
pub fn request_accessibility() {
    if allowed() {
        return;
    }
    // SAFETY: the exported AX key is a borrowed CFString and the dictionary
    // stays alive for the entire call.
    unsafe {
        let prompt = CFString::wrap_under_get_rule(kAXTrustedCheckOptionPrompt);
        let options = CFDictionary::from_CFType_pairs(&[(prompt, CFBoolean::true_value())]);
        AXIsProcessTrustedWithOptions(options.as_concrete_TypeRef());
    }
}

pub fn after_restart() -> bool {
    std::env::current_exe()
        .and_then(|exe| Command::new(exe).arg("--check-paste-access").status())
        .is_ok_and(|status| status.success())
}

pub fn notice(restart: bool) -> &'static str {
    if allowed() {
        ""
    } else if restart {
        "pasteRestart"
    } else {
        "pastePermission"
    }
}

pub fn frontmost_pid() -> Option<i64> {
    NSWorkspace::sharedWorkspace()
        .frontmostApplication()
        .map(|app| i64::from(app.processIdentifier()))
        .filter(|&pid| pid > 0)
}

fn focused(pid: i64) -> bool {
    frontmost_pid() == Some(pid)
}

// Materialize the old representations before taking ownership. Never overwrite
// a more recent copy, even if the user copied exactly the same string.
type Items = Vec<Retained<ProtocolObject<dyn NSPasteboardWriting>>>;

fn snapshot(board: &NSPasteboard) -> Option<Items> {
    let old = board.pasteboardItems()?;
    let mut items = Vec::new();
    for item in old.iter() {
        let copy = NSPasteboardItem::new();
        for kind in item.types().iter() {
            if let Some(data) = item.dataForType(&kind) {
                copy.setData_forType(&data, &kind);
            }
        }
        // Some apps supply private or lazy types we cannot reproduce.
        // Leave the transcript in the clipboard instead of restoring an empty item.
        if copy.types().is_empty() {
            return None;
        }
        items.push(ProtocolObject::from_retained(copy));
    }
    Some(items)
}

pub struct Clipboard {
    pub change: isize,
    items: Option<Items>,
}

impl Drop for Clipboard {
    fn drop(&mut self) {
        let Some(items) = self.items.take() else {
            return;
        };
        let board = NSPasteboard::generalPasteboard();
        if self.change == board.changeCount() {
            board.clearContents();
            if !items.is_empty() {
                board.writeObjects(&NSArray::from_retained_slice(&items));
            }
        }
    }
}

pub enum Outcome {
    Posted(Clipboard),
    Inserted,
    Copied,
    Unsupported,
}

fn check_target(pid: i64, change: isize) -> Result<(), &'static str> {
    if !focused(pid) {
        return Err("pasteTargetChanged");
    }
    if NSPasteboard::generalPasteboard().changeCount() != change {
        return Err("pasteClipboardChanged");
    }
    Ok(())
}

pub fn paste(text: &str, pid: i64) -> Result<Outcome, &'static str> {
    let route = access();
    let board = NSPasteboard::generalPasteboard();
    let before = board.changeCount();
    let items = if route == Access::CopyOnly {
        None
    } else {
        check_target(pid, before)?;
        let items = snapshot(&board);
        check_target(pid, before)?;
        items
    };
    let change = board.clearContents();
    let mut saved = Clipboard { change, items };
    if !board.setString_forType(&NSString::from_str(text), unsafe { NSPasteboardTypeString }) {
        return Err("copyFailed");
    }
    if route == Access::CopyOnly {
        return Ok(Outcome::Copied);
    }
    check_target(pid, change)?;
    if route == Access::CommandV {
        if !CGPreflightPostEventAccess() {
            saved.items = None;
            return Ok(Outcome::Copied);
        }
        with_command_v(|event| CGEvent::post(CGEventTapLocation::SessionEventTap, Some(event)))?;
        return Ok(Outcome::Posted(saved));
    }

    // Resolve Paste only after writing plain text. Apps can disable or
    // rebuild their Edit menu based on the previous clipboard's types.
    // SAFETY: check_target matched a live pid. Create returns an owned AX element.
    let raw = unsafe { AXUIElementCreateApplication(pid as i32) };
    if !raw.is_null() {
        let app = unsafe { CFType::wrap_under_create_rule(raw) };
        unsafe {
            AXUIElementSetMessagingTimeout(app.as_CFTypeRef(), 0.4);
        }
        let menu = paste_item(&app);
        check_target(pid, change)?;
        if let Some(item) = menu {
            let press = CFString::new("AXPress");
            // SAFETY: both the item and the action are retained for this call.
            let code = unsafe {
                AXUIElementPerformAction(item.as_CFTypeRef(), press.as_concrete_TypeRef())
            };
            if code == 0 {
                return Ok(Outcome::Posted(saved));
            }
        } else if insert_selected(text, &app, pid).is_ok() {
            return Ok(Outcome::Inserted);
        }
    }
    saved.items = None;
    Ok(Outcome::Unsupported)
}

// Exercise the same event construction in the bundle smoke test without
// touching the user's clipboard, prompting for access, or sending keystrokes.
pub fn with_command_v(mut handle: impl FnMut(&CGEvent)) -> Result<(), &'static str> {
    let source =
        CGEventSource::new(CGEventSourceStateID::CombinedSessionState).ok_or("pasteFailed")?;
    let key = |down| CGEvent::new_keyboard_event(Some(&source), 0x09, down).ok_or("pasteFailed");
    let events = [key(true)?, key(false)?];
    // Some applications check the device-specific left Command flag as well.
    let flags = CGEventFlags::MaskCommand | CGEventFlags::from_bits_retain(0x08);
    for event in events {
        CGEvent::set_flags(Some(&event), flags);
        handle(&event);
    }
    Ok(())
}
