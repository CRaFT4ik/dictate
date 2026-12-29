//! Each caller serializes access and copies the transcript before its next call.
use std::ffi::{CStr, CString, c_char};
use std::fmt::Write;
use std::panic::{catch_unwind, AssertUnwindSafe};
use tinyasr::{Models, Transcription, DEFAULT_BEAM, lid};

const RATE: usize = 16000;

struct Route {
    code: String,
    path: String,
}

pub struct Decoder {
    models: Option<Models>,
    loaded: String,
    vad: String,
    routes: Vec<Route>,
    detector: Option<lid::Model>,
    result: CString,
}

impl Decoder {
    fn select(&mut self, index: usize) -> Option<(&Models, &str)> {
        let route = &self.routes[index];
        // An extra language in the same pack never reloads the weights. Keep
        // just one ASR pack resident, even on a phone with many installed.
        if self.models.is_none() || self.loaded != route.path {
            self.models = None;
            let mut model = Models::load_file(&route.path, &self.vad).ok()?;
            model.set_threads(2);
            self.loaded.clone_from(&route.path);
            self.models = Some(model);
        }
        Some((self.models.as_ref()?, &route.code))
    }

    fn sections(&self, audio: &[f32]) -> Vec<(usize, usize)> {
        let mut sections = vec![(0, 0)];
        let Some(detector) = &self.detector else { return sections };
        let codes: Vec<_> = self.routes.iter().map(|r| r.code.as_str()).collect();
        let ranges = detector.speech_ranges(audio).unwrap_or_default();
        if ranges.is_empty() { return Vec::new(); }
        let mut start = 0;
        for i in 0..ranges.len() {
            let end = ranges[i].1;
            // Silero pads each side by 200 ms. Leave room for VAD frame rounding.
            if i + 1 < ranges.len() && ranges[i+1].0 - end < RATE / 3 { continue; }
            let mut speech = Vec::new();
            for &(a,b) in &ranges[start..=i] {
                speech.extend_from_slice(&audio[a..b.min(a + 8 * RATE - speech.len())]);
                if speech.len() == 8 * RATE { break; }
            }
            let previous = sections.last().unwrap().1;
            let index = if speech.len() < RATE / 2 {
                previous
            } else {
                let probs = detector.predict_parallel(&speech, lid::Mode::Fast);
                let restricted = detector.restrict(&probs, &codes);
                // "other" pools all unselected languages. On short phrases it
                // can outweigh even a clear winner among the user's choices.
                let ranked = detector.top(&restricted, 3);
                let mut candidates = ranked.into_iter().filter_map(|(lang, p)| {
                    let i = codes.iter().position(|&c| {
                        let base = c.split(['-', '_']).next().unwrap_or(c);
                        c.eq_ignore_ascii_case(lang) || base.eq_ignore_ascii_case(lang)
                            || (base == c && lang.split('-').next() == Some(c))
                    })?;
                    Some((i, p))
                });
                match candidates.next() {
                    Some((i, p)) if p >= 0.12 && p >= 1.8 * candidates.next().map_or(0.0, |v| v.1) => i,
                    _ => previous,
                }
            };
            // Adjacent phrases in the same language retain their joint context.
            // Recompute on every preview so a longer phrase can correct the draft.
            if start == 0 { sections[0].1 = index; }
            else if index != previous {
                sections.push(((ranges[start-1].1 + ranges[start].0) / 2, index));
            }
            start = i + 1;
        }
        sections
    }

    fn decode(&mut self, audio: &[f32]) -> Option<*const c_char> {
        let mut out = String::new();
        let sections = self.sections(audio);
        for (i, &(start, index)) in sections.iter().enumerate() {
            let end = sections.get(i + 1).map_or(audio.len(), |s| s.0);
            let (models, language) = self.select(index)?;
            let mut file = Transcription::new(models, language, DEFAULT_BEAM).ok()?;
            let mut drain = |file: &mut Transcription| {
                for word in file.flatten() {
                    let space = if !out.is_empty() && !word.join { " " } else { "" };
                    let at = word.start + start as f32 / RATE as f32;
                    writeln!(out, "{}\t{}{}", at, space, word.text.replace(['\n', '\r'], " ")).unwrap();
                }
            };
            for part in audio[start..end].chunks(RATE) {
                file.push(part);
                drain(&mut file);
            }
            file.finish();
            drain(&mut file);
        }
        self.result = CString::new(out).ok()?;
        Some(self.result.as_ptr())
    }
}

unsafe fn string(ptr: *const c_char) -> Option<String> {
    if ptr.is_null() { return None; }
    unsafe { CStr::from_ptr(ptr) }.to_str().ok().map(str::to_owned)
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_open(asr: *const c_char, vad: *const c_char, lang: *const c_char) -> *mut Decoder {
    catch_unwind(|| {
        let mut decoder = Decoder {
            models: None, loaded: String::new(), vad: unsafe { string(vad)? },
            routes: vec![Route { code: unsafe { string(lang)? }, path: unsafe { string(asr)? } }],
            detector: None, result: CString::default()
        };
        let (models, code) = decoder.select(0)?;
        Transcription::new(models, code, DEFAULT_BEAM).ok()?;
        Some(Box::into_raw(Box::new(decoder)))
    }).ok().flatten().unwrap_or(std::ptr::null_mut())
}

// Called only for additional candidates. Fixed language mode needs no detector.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_add_language(handle: *mut Decoder, lid: *const c_char,
    asr: *const c_char, lang: *const c_char) -> i32 {
    catch_unwind(AssertUnwindSafe(|| {
        let decoder = unsafe { handle.as_mut() }?;
        let route = Route { code: unsafe { string(lang)? }, path: unsafe { string(asr)? } };
        if decoder.detector.is_none() {
            let mut model = lid::Model::from_file(unsafe { string(lid)? }).ok()?;
            model.set_vad(&std::fs::read(&decoder.vad).ok()?).ok()?;
            model.set_threads(2);
            decoder.detector = Some(model);
        }
        decoder.routes.push(route);
        Some(1)
    })).ok().flatten().unwrap_or(0)
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_detect(handle: *mut Decoder, pcm: *const f32, count: usize) -> i32 {
    catch_unwind(AssertUnwindSafe(|| {
        let decoder = unsafe { handle.as_ref() }?;
        if pcm.is_null() || count == 0 { return None; }
        let audio = unsafe { std::slice::from_raw_parts(pcm, count) };
        decoder.sections(audio).last().map(|&(_, i)| i as i32)
    })).ok().flatten().unwrap_or(-1)
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_decode(handle: *mut Decoder, pcm: *const f32, count: usize) -> *const c_char {
    catch_unwind(AssertUnwindSafe(|| {
        let decoder = unsafe { handle.as_mut() }?;
        if pcm.is_null() || count == 0 { return None; }
        decoder.decode(unsafe { std::slice::from_raw_parts(pcm, count) })
    })).ok().flatten().unwrap_or(std::ptr::null())
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn dictate_close(handle: *mut Decoder) {
    if !handle.is_null() { drop(unsafe { Box::from_raw(handle) }); }
}
