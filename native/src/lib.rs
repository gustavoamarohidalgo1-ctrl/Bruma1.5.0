use adblock::engine::Engine;
use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use std::collections::HashSet;
use std::sync::RwLock;

// Slots are stable, independent of the order in which a download completes.
// Category bits are also used in the Kotlin policy and as exclusive hit codes.
const ADS: i32 = 1;
const TRACKERS: i32 = 2;
const EASY: usize = 0;
const SPANISH: usize = 1;
const PRIVATE: usize = 2;
type Engines = [Option<Engine>; 3];
static ACTIVE: RwLock<Engines> = RwLock::new([None, None, None]);

fn engine_for(list: String) -> Engine {
    let mut set = FilterSet::new(false);
    set.add_filter_list(list, ParseOptions::default());
    Engine::new_with_filter_set(set)
}

// Use known positive and negative examples before writing a download to cache
// and again when loading a cached/packaged engine. Do not install partial lists.
fn healthy(slot: usize, engine: &Engine) -> bool {
    let (url, kind) = match slot {
        EASY => ("https://ad.doubleclick.net/ads/pixel.png", "image"),
        SPANISH => ("https://example.org/banner-publicidad-prueba.jpg", "image"),
        PRIVATE => ("https://www.google-analytics.com/punto.js", "script"),
        _ => return false,
    };
    let check = |url: &str, kind: &str| {
        Request::new(url, "https://example.org/", kind, "GET")
            .is_ok_and(|r| engine.check_network_request(&r).should_block())
    };
    check(url, kind)
        && !check("https://example.org/video.webm", "media")
        && !check("https://example.org/reproductor.js", "script")
        && !check("https://example.org/", "document")
}

pub fn compile(slot: usize, list: String) -> Option<Vec<u8>> {
    let engine = engine_for(list);
    healthy(slot, &engine).then(|| engine.serialize())
}

pub fn install(slot: usize, data: &[u8]) -> bool {
    let mut candidate = Engine::default();
    if slot > PRIVATE || candidate.deserialize(data).is_err() || !healthy(slot, &candidate) {
        return false;
    }
    // Build and release expensive native state outside the critical section.
    let old = match ACTIVE.write() {
        Ok(mut engines) => engines[slot].replace(candidate),
        Err(_) => return false,
    };
    drop(old);
    true
}

fn decision(engines: &Engines, request: &Request, mask: i32) -> i32 {
    // Count a dual match once. An ad exception must never disable EasyPrivacy.
    if mask & TRACKERS != 0
        && engines[PRIVATE]
            .as_ref()
            .is_some_and(|e| e.check_network_request(request).should_block())
    {
        return TRACKERS;
    }
    if mask & ADS == 0 {
        return 0;
    }
    let (mut matched, mut except) = (false, false);
    for engine in engines[..=SPANISH].iter().flatten() {
        let hit = engine.check_network_request_subset(request, matched, true);
        if hit.important {
            return ADS;
        }
        matched |= hit.filter.is_some();
        except |= hit.exception.is_some();
    }
    if matched && !except {
        ADS
    } else {
        0
    }
}

pub fn classify(url: &str, source: &str, kind: &str, method: &str, mask: i32) -> i32 {
    let Ok(request) = Request::new(url, source, kind, method) else {
        return 0;
    };
    ACTIVE
        .read()
        .map(|engines| decision(&engines, &request, mask))
        .unwrap_or(0)
}

fn cosmetic(engines: &Engines, url: &str, tokens: &str, mask: i32, base: bool) -> String {
    // The Android observer emits small batches. Also handle larger callers,
    // including the previous 48 KiB boundary, without dropping a whole batch.
    if tokens.len() > 512 * 1024 {
        return "[]".into();
    }
    let (classes, ids): (Vec<String>, Vec<String>) =
        serde_json::from_str(tokens).unwrap_or_default();
    let valid = |v: &&String| !v.is_empty() && v.len() <= 384;
    let mut hide = HashSet::new();
    for (bit, slots) in [(ADS, &engines[..=SPANISH]), (TRACKERS, &engines[PRIVATE..])] {
        if mask & bit == 0 {
            continue;
        }
        let mut except = HashSet::new();
        let mut generic = true;
        let mut group = HashSet::new();
        for engine in slots.iter().flatten() {
            let resources = engine.url_cosmetic_resources(url);
            if base {
                group.extend(resources.hide_selectors);
            }
            generic &= !resources.generichide;
            except.extend(resources.exceptions);
        }
        if generic && (!classes.is_empty() || !ids.is_empty()) {
            for engine in slots.iter().flatten() {
                group.extend(engine.hidden_class_id_selectors(
                    classes.iter().filter(valid),
                    ids.iter().filter(valid),
                    &except,
                ));
            }
        }
        hide.extend(group.into_iter().filter(|s| !except.contains(s)));
    }
    // Return CSS selectors as data only. Never send filter-supplied scriptlets.
    let mut selectors: Vec<_> = hide
        .into_iter()
        .filter(|s| {
            !s.is_empty()
                && s.len() <= 600
                && !s.contains(['{', '}', '@', '\n', '\r', '\\'])
                && !s.to_ascii_lowercase().contains("url(")
        })
        .collect();
    selectors.sort_unstable();
    serde_json::to_string(&selectors).unwrap_or_else(|_| "[]".into())
}

mod android {
    use jni::{
        objects::{JByteArray, JObject, JString},
        sys::{jboolean, jbyteArray, jint, jstring},
        JNIEnv,
    };
    use std::panic::{catch_unwind, AssertUnwindSafe};
    use std::ptr::null_mut;
    fn read(env: &mut JNIEnv, s: &JString) -> String {
        env.get_string(s).map(Into::into).unwrap_or_default()
    }
    #[no_mangle]
    pub extern "system" fn Java_app_bruma_browser_RulesNative_install(
        env: JNIEnv,
        _obj: JObject,
        slot: jint,
        data: JByteArray,
    ) -> jboolean {
        catch_unwind(AssertUnwindSafe(|| {
            env.convert_byte_array(data)
                .is_ok_and(|b| super::install(slot as usize, &b))
        }))
        .unwrap_or(false) as jboolean
    }
    #[no_mangle]
    pub extern "system" fn Java_app_bruma_browser_RulesNative_compile(
        env: JNIEnv,
        _obj: JObject,
        slot: jint,
        data: JByteArray,
    ) -> jbyteArray {
        catch_unwind(AssertUnwindSafe(|| {
            let source = String::from_utf8(env.convert_byte_array(data).ok()?).ok()?;
            let binary = super::compile(slot as usize, source)?;
            Some(env.byte_array_from_slice(&binary).ok()?.into_raw())
        }))
        .ok()
        .flatten()
        .unwrap_or(null_mut())
    }
    #[no_mangle]
    pub extern "system" fn Java_app_bruma_browser_RulesNative_classify(
        mut env: JNIEnv,
        _obj: JObject,
        url: JString,
        source: JString,
        kind: JString,
        method: JString,
        mask: jint,
    ) -> jint {
        catch_unwind(AssertUnwindSafe(|| {
            super::classify(
                &read(&mut env, &url),
                &read(&mut env, &source),
                &read(&mut env, &kind),
                &read(&mut env, &method),
                mask,
            )
        }))
        .unwrap_or(0)
    }
    #[no_mangle]
    pub extern "system" fn Java_app_bruma_browser_RulesNative_selectors(
        mut env: JNIEnv,
        _obj: JObject,
        url: JString,
        tokens: JString,
        mask: jint,
        base: jboolean,
    ) -> jstring {
        catch_unwind(AssertUnwindSafe(|| {
            let url = read(&mut env, &url);
            let tokens = read(&mut env, &tokens);
            let data = super::ACTIVE
                .read()
                .map(|engines| super::cosmetic(&engines, &url, &tokens, mask, base != 0))
                .ok()?;
            Some(env.new_string(data).ok()?.into_raw())
        }))
        .ok()
        .flatten()
        .unwrap_or(null_mut())
    }
}

#[cfg(test)]
mod tests;
