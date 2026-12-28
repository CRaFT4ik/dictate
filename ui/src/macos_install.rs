#[cfg(target_os = "macos")]
use core_foundation::{
    base::TCFType,
    bundle::{CFBundle, CFBundleGetIdentifier},
    string::CFString,
    url::CFURLRef,
};
use std::{fs, io, os::unix::fs::MetadataExt, path::Path};

#[cfg(target_os = "macos")]
#[link(name = "CoreServices", kind = "framework")]
extern "C" {
    fn LSRegisterURL(url: CFURLRef, update: u8) -> i32;
}

#[cfg(target_os = "macos")]
fn register() -> io::Result<String> {
    let bundle = CFBundle::main_bundle();
    let url = bundle
        .bundle_url()
        .ok_or_else(|| io::Error::other("Missing app URL"))?;
    // SAFETY: the bundle owns its identifier and url is alive during registration.
    let id = unsafe { CFBundleGetIdentifier(bundle.as_concrete_TypeRef()) };
    if id.is_null() {
        return Err(io::Error::other("Missing bundle identifier"));
    }
    let id = unsafe { CFString::wrap_under_get_rule(id) }.to_string();
    if id != "io.github.craft4ik.dictate" {
        return Err(io::Error::other("Unexpected bundle identifier"));
    }
    let status = unsafe { LSRegisterURL(url.as_concrete_TypeRef(), 1) };
    if status != 0 {
        return Err(io::Error::other(format!("Launch Services error {status}")));
    }
    Ok(id)
}

#[cfg(target_os = "macos")]
pub fn prepare(home: &Path, executable: &Path) -> io::Result<()> {
    prepare_install(
        home,
        executable,
        home.join("voice_key.json").is_file(),
        crate::macos_paste::allowed,
        register,
        |id| {
            let result = std::process::Command::new("/usr/bin/tccutil")
                .args(["reset", "Accessibility", id])
                .output()?;
            if !result.status.success() {
                return Err(io::Error::other(
                    String::from_utf8_lossy(&result.stderr).into_owned(),
                ));
            }
            Ok(())
        },
    )
}

fn prepare_install(
    home: &Path,
    executable: &Path,
    configured: bool,
    allowed: impl Fn() -> bool,
    register: impl FnOnce() -> io::Result<String>,
    reset: impl FnOnce(&str) -> io::Result<()>,
) -> io::Result<()> {
    // Re-extracting even the same zip creates a new file. Moving the bundle
    // on the same volume or restarting Dictate preserves this identity.
    let file = fs::metadata(executable)?;
    let installation = format!(
        "{}:{}:{}:{}",
        file.ino(),
        file.created()?
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos(),
        file.mtime(),
        file.mtime_nsec()
    );
    let marker = home.join(".paste-install");
    match fs::read_to_string(&marker) {
        Ok(previous) if previous == installation => return Ok(()),
        Err(e) if e.kind() != io::ErrorKind::NotFound => return Err(e),
        _ => {}
    }
    // Record before tccutil so a relaunch or error cannot loop a reset.
    let tmp = home.join(format!(".paste-install-{}", std::process::id()));
    fs::write(&tmp, installation)?;
    fs::rename(tmp, marker)?;
    if !configured || allowed() {
        return Ok(());
    }

    let id = register()?;
    if !allowed() {
        reset(&id)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::Cell;

    #[test]
    fn only_a_replacement_with_no_usable_access_triggers_recovery() -> io::Result<()> {
        let home =
            std::env::temp_dir().join(format!("dictate-install-test-{}", std::process::id()));
        fs::create_dir(&home)?;
        let exe = home.join("Dictate");
        let install = || -> io::Result<()> {
            let new = home.join("new");
            fs::write(&new, b"same archive")?;
            fs::rename(new, &exe)
        };
        let registrations = Cell::new(0);
        let resets = Cell::new(0);
        let run = |configured, initial, refreshed| {
            let access = Cell::new(initial);
            prepare_install(
                &home,
                &exe,
                configured,
                || access.get(),
                || {
                    registrations.set(registrations.get() + 1);
                    access.set(refreshed);
                    Ok("dictate.test".into())
                },
                |id| {
                    assert_eq!(id, "dictate.test");
                    resets.set(resets.get() + 1);
                    Ok(())
                },
            )
        };
        install()?;
        run(false, false, false)?;
        run(true, false, false)?;
        install()?;
        run(true, true, true)?;
        assert_eq!(registrations.get(), 0);
        install()?;
        run(true, false, true)?;
        assert_eq!(resets.get(), 0);
        install()?;
        run(true, false, false)?;
        run(true, false, false)?;
        assert_eq!((registrations.get(), resets.get()), (2, 1));
        fs::remove_dir_all(home)
    }
}
