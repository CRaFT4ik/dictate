//! Same full-context recognizer on desktop, Android and iOS. The caller
//! serializes use of a model and copies the result before its next call.
use std::ffi::{CStr, CString, c_char};
use std::fmt::Write;
use std::panic::{catch_unwind, AssertUnwindSafe};
use tinyasr::{Models, Transcription, DEFAULT_BEAM};

pub struct Decoder {
    models: Models,
    language: String,
    result: CString,
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_open(asr: *const c_char, vad: *const c_char, lang: *const c_char) -> *mut Decoder {
    catch_unwind(|| {
        let string = |p| unsafe { CStr::from_ptr(p) }.to_str().ok();
        let mut models = Models::load_file(string(asr)?, string(vad)?).ok()?;
        let language = string(lang)?.to_owned();
        Transcription::new(&models, &language, DEFAULT_BEAM).ok()?;
        models.set_threads(2);
        Some(Box::into_raw(Box::new(Decoder { models, language, result: CString::default() })))
    }).ok().flatten().unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_decode(handle: *mut Decoder, pcm: *const f32, count: usize) -> *const c_char {
    catch_unwind(AssertUnwindSafe(|| {
        let decoder = unsafe { handle.as_mut() }?;
        if pcm.is_null() || count == 0 { return None; }
        let audio = unsafe { std::slice::from_raw_parts(pcm, count) };
        let mut file = Transcription::new(&decoder.models, &decoder.language, DEFAULT_BEAM).ok()?;
        let mut out = String::new();
        // Keep word boundaries for Dictate's pause correction. The first tab
        // separates time from text, including any leading space.
        let mut drain = |file: &mut Transcription| {
            for word in file.flatten() {
                let space = if !out.is_empty() && !word.join { " " } else { "" };
                writeln!(out, "{}\t{}{}", word.start, space, word.text.replace(['\n', '\r'], " ")).unwrap();
            }
        };
        for part in audio.chunks(16000) {
            file.push(part);
            drain(&mut file);
        }
        file.finish();
        drain(&mut file);
        decoder.result = CString::new(out).ok()?;
        Some(decoder.result.as_ptr())
    })).ok().flatten().unwrap_or(std::ptr::null())
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_close(handle: *mut Decoder) {
    if !handle.is_null() { drop(unsafe { Box::from_raw(handle) }); }
}
