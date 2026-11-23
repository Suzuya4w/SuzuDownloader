use adblock::Engine;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use serde::Serialize;
use std::sync::Mutex;

#[derive(Serialize)]
pub struct CosmeticPayload {
    pub hide_selectors: Vec<String>,
    pub injected_script: String,
    pub generichide: bool,
}

fn load_resources_into_engine(engine: &mut Engine, resources_json: &str) {
    if resources_json.trim().is_empty() {
        return;
    }
    if let Ok(resource_list) = serde_json::from_str::<Vec<adblock::resources::Resource>>(resources_json) {
        engine.use_resources(resource_list);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_suzu_downloader_adblock_BraveAdblockBridge_createEngineFromRules(
    mut env: JNIEnv,
    _class: JClass,
    rules: JString,
    resources_json: JString,
) -> jlong {
    let rules_str: String = match env.get_string(&rules) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };

    let mut engine = Engine::new_with_list_text(rules_str);

    if let Ok(res_str) = env.get_string(&resources_json) {
        let res_str: String = res_str.into();
        load_resources_into_engine(&mut engine, &res_str);
    }

    let boxed = Box::new(Mutex::new(engine));
    Box::into_raw(boxed) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_suzu_downloader_adblock_BraveAdblockBridge_createEngineFromSerialized(
    mut env: JNIEnv,
    _class: JClass,
    serialized: JByteArray,
    resources_json: JString,
) -> jlong {
    let bytes = match env.convert_byte_array(&serialized) {
        Ok(b) => b,
        Err(_) => return 0,
    };

    let mut engine = Engine::default();
    if engine.deserialize(&bytes).is_err() {
        return 0;
    }

    if let Ok(res_str) = env.get_string(&resources_json) {
        let res_str: String = res_str.into();
        load_resources_into_engine(&mut engine, &res_str);
    }

    let boxed = Box::new(Mutex::new(engine));
    Box::into_raw(boxed) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_suzu_downloader_adblock_BraveAdblockBridge_serializeEngine(
    env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
) -> jbyteArray {
    if engine_ptr == 0 {
        return std::ptr::null_mut();
    }
    let mutex = unsafe { &*(engine_ptr as *const Mutex<Engine>) };
    let engine = match mutex.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    let serialized = engine.serialize();

    match env.byte_array_from_slice(&serialized) {
        Ok(arr) => arr.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_suzu_downloader_adblock_BraveAdblockBridge_shouldBlock(
    mut env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
    url: JString,
    source_url: JString,
    request_type: JString,
    method: JString,
) -> jboolean {
    if engine_ptr == 0 {
        return JNI_FALSE;
    }

    let url_str: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let source_str: String = match env.get_string(&source_url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let type_str: String = match env.get_string(&request_type) {
        Ok(s) => s.into(),
        Err(_) => "other".to_string(),
    };
    let method_str: String = match env.get_string(&method) {
        Ok(s) => s.into(),
        Err(_) => "GET".to_string(),
    };

    let req = match adblock::request::Request::new(&url_str, &source_str, &type_str, &method_str) {
        Ok(r) => r,
        Err(_) => return JNI_FALSE,
    };

    let mutex = unsafe { &*(engine_ptr as *const Mutex<Engine>) };
    let engine = match mutex.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };

    if engine.check_network_request(&req).should_block() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_suzu_downloader_adblock_BraveAdblockBridge_getCosmeticResources(
    mut env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
    url: JString,
) -> jstring {
    if engine_ptr == 0 {
        return std::ptr::null_mut();
    }

    let url_str: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    let mutex = unsafe { &*(engine_ptr as *const Mutex<Engine>) };
    let engine = match mutex.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };

    let resources = engine.url_cosmetic_resources(&url_str);
    let mut selectors: Vec<String> = resources.hide_selectors.into_iter().collect();
    selectors.sort();

    let payload = CosmeticPayload {
        hide_selectors: selectors,
        injected_script: resources.injected_script,
        generichide: resources.generichide,
    };

    let json = match serde_json::to_string(&payload) {
        Ok(j) => j,
        Err(_) => return std::ptr::null_mut(),
    };

    match env.new_string(json) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_suzu_downloader_adblock_BraveAdblockBridge_destroyEngine(
    _env: JNIEnv,
    _class: JClass,
    engine_ptr: jlong,
) {
    if engine_ptr != 0 {
        unsafe {
            let _ = Box::from_raw(engine_ptr as *mut Mutex<Engine>);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_engine_workflow() {
        let rules = "
-ad-banner.
||doubleclick.net^
example.com##.ad-container
";
        let engine = Engine::new_with_list_text(rules);
        let mutex = Mutex::new(engine);
        let serialized = mutex.lock().unwrap().serialize();
        assert!(!serialized.is_empty());

        let mut deserialized = Engine::default();
        deserialized.deserialize(&serialized).unwrap();
        let mutex_deser = Mutex::new(deserialized);

        let req = adblock::request::Request::new(
            "https://doubleclick.net/ad.js",
            "https://example.com",
            "script",
            "GET",
        ).unwrap();
        assert!(mutex_deser.lock().unwrap().check_network_request(&req).should_block());

        let cosmetic = mutex_deser.lock().unwrap().url_cosmetic_resources("https://example.com");
        assert!(cosmetic.hide_selectors.contains(".ad-container"));

        // Test edge-case URLs
        let _ = mutex_deser.lock().unwrap().url_cosmetic_resources("about:blank");
        let _ = mutex_deser.lock().unwrap().url_cosmetic_resources("");
        let _ = mutex_deser.lock().unwrap().url_cosmetic_resources("data:text/html,test");
    }

    #[test]
    fn test_engine_with_resources() {
        let rules = "
-ad-banner.
||doubleclick.net^
example.com##+js(no-window-open-if)
";
        let resources = r#"[
            {
                "name": "no-window-open-if.js",
                "aliases": ["no-window-open-if"],
                "kind": { "mime": "application/javascript" },
                "content": "KGZ1bmN0aW9uKCkgeyBjb25zb2xlLmxvZygnbm8gd2luZG93IG9wZW4nKTsgfSkoKTs="
            }
        ]"#;

        let mut engine = Engine::new_with_list_text(rules);
        load_resources_into_engine(&mut engine, resources);
        let cosmetic = engine.url_cosmetic_resources("https://example.com");
        assert!(!cosmetic.injected_script.is_empty(), "Injected script should not be empty!");

        // Test with the actual resources.json file
        let actual_resources = std::fs::read_to_string("../app/src/main/assets/resources.json").unwrap();
        let mut actual_engine = Engine::new_with_list_text(rules);
        load_resources_into_engine(&mut actual_engine, &actual_resources);
        let cosmetic2 = actual_engine.url_cosmetic_resources("https://example.com");
        assert!(!cosmetic2.injected_script.is_empty(), "Injected script with actual resources should not be empty!");

        // Test combined rules if present
        if let Ok(combined) = std::fs::read_to_string("../app/src/main/assets/adblock_rules.txt") {
            let start = std::time::Instant::now();
            let mut engine = Engine::new_with_list_text(&combined);
            println!("Parsed {} rules in {:?}", combined.lines().count(), start.elapsed());
            load_resources_into_engine(&mut engine, &actual_resources);
            let ser_start = std::time::Instant::now();
            let serialized = engine.serialize();
            println!("Serialized size: {} bytes in {:?}", serialized.len(), ser_start.elapsed());
            let deser_start = std::time::Instant::now();
            let mut deser_engine = Engine::default();
            deser_engine.deserialize(&serialized).unwrap();
            load_resources_into_engine(&mut deser_engine, &actual_resources);
            println!("Deserialized in {:?}", deser_start.elapsed());
        }
    }
}
