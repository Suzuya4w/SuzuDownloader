use adblock::Engine;
use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jbyteArray, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use serde::{Deserialize, Serialize};
use std::sync::Mutex;

const SERIALIZED_MAGIC: &[u8; 6] = b"SZABV3";

struct EngineBundle {
    main: Engine,
    popup: Engine,
    wildcard_popup: WildcardPopupMatcher,
}

#[derive(Serialize)]
pub struct CosmeticPayload {
    pub hide_selectors: Vec<String>,
    pub injected_script: String,
    pub generichide: bool,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
struct DomainMatcher {
    include: Vec<String>,
    exclude: Vec<String>,
}

impl DomainMatcher {
    fn is_empty(&self) -> bool {
        self.include.is_empty() && self.exclude.is_empty()
    }

    fn parse_pipe_list(&mut self, value: &str) {
        for raw in value.split('|') {
            let trimmed = raw.trim().to_ascii_lowercase();
            if trimmed.is_empty() {
                continue;
            }
            if let Some(neg) = trimmed.strip_prefix('~') {
                if !neg.is_empty() {
                    self.exclude.push(neg.to_string());
                }
            } else {
                self.include.push(trimmed);
            }
        }
    }

    fn matches(&self, host: &str) -> bool {
        if self.exclude.iter().any(|d| host_matches_rule_domain(host, d)) {
            return false;
        }
        if self.include.is_empty() {
            return true;
        }
        if host.is_empty() {
            return false;
        }
        self.include.iter().any(|d| host_matches_rule_domain(host, d))
    }
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
struct WildcardPopupRule {
    /// `Some(true)` = 3p only, `Some(false)` = 1p only, `None` = any
    third_party: Option<bool>,
    source: DomainMatcher,
    to: DomainMatcher,
    denyallow: Vec<String>,
    important: bool,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
struct PopupExceptionRule {
    /// `None` untuk wildcard exception (`@@*$popup,...`), `Some(host)` untuk `@@||host^...`
    target_host: Option<String>,
    path_prefix: Option<String>,
    third_party: Option<bool>,
    source: DomainMatcher,
    to: DomainMatcher,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
struct WildcardPopupMatcher {
    blocks: Vec<WildcardPopupRule>,
    exceptions: Vec<PopupExceptionRule>,
}

impl WildcardPopupMatcher {
    fn should_block(&self, url: &str, source_url: &str) -> bool {
        if self.blocks.is_empty() {
            return false;
        }
        let Some(url_host) = extract_host(url) else {
            return false;
        };
        let source_host = extract_host(source_url).unwrap_or_default();
        let is_3p = if source_host.is_empty() {
            false
        } else {
            base_domain(&url_host) != base_domain(&source_host)
        };

        let matched_important = self.blocks.iter().any(|rule| {
            rule.important && rule_matches_wildcard(rule, &url_host, &source_host, is_3p)
        });
        if matched_important {
            return true;
        }

        let matched_block = self
            .blocks
            .iter()
            .any(|rule| rule_matches_wildcard(rule, &url_host, &source_host, is_3p));
        if !matched_block {
            return false;
        }

        let path = extract_path(url);
        let is_excepted = self.exceptions.iter().any(|ex| {
            if let Some(tp) = ex.third_party {
                if tp != is_3p {
                    return false;
                }
            }
            if let Some(ref target_host) = ex.target_host {
                if !host_matches_domain(&url_host, target_host) {
                    return false;
                }
            }
            if let Some(ref prefix) = ex.path_prefix {
                if !path.starts_with(prefix) {
                    return false;
                }
            }
            ex.source.matches(&source_host) && ex.to.matches(&url_host)
        });

        !is_excepted
    }
}

fn rule_matches_wildcard(
    rule: &WildcardPopupRule,
    url_host: &str,
    source_host: &str,
    is_3p: bool,
) -> bool {
    if let Some(tp) = rule.third_party {
        if tp != is_3p {
            return false;
        }
    }
    if rule
        .denyallow
        .iter()
        .any(|d| host_matches_rule_domain(url_host, d))
    {
        return false;
    }
    rule.source.matches(source_host) && rule.to.matches(url_host)
}

fn extract_host(url: &str) -> Option<String> {
    let trimmed = url.trim();
    let idx = trimmed.find("://")?;
    let after_scheme = &trimmed[idx + 3..];
    let authority = after_scheme.split(['/', '?', '#']).next().unwrap_or("");
    let host_port = authority.rsplit('@').next().unwrap_or(authority);
    let host = if host_port.starts_with('[') {
        let end = host_port.find(']')?;
        &host_port[..=end]
    } else {
        host_port.split(':').next().unwrap_or("")
    };
    let clean = host.trim_end_matches('.').to_ascii_lowercase();
    if clean.is_empty() {
        None
    } else {
        Some(clean)
    }
}

fn extract_path(url: &str) -> &str {
    let trimmed = url.trim();
    let Some(idx) = trimmed.find("://") else {
        return "/";
    };
    let after_scheme = &trimmed[idx + 3..];
    match after_scheme.find('/') {
        Some(slash) => after_scheme[slash..].split(['?', '#']).next().unwrap_or("/"),
        None => "/",
    }
}

fn is_two_label_public_suffix(suffix: &str) -> bool {
    matches!(
        suffix,
        "co.id"
            | "or.id"
            | "ac.id"
            | "web.id"
            | "my.id"
            | "go.id"
            | "sch.id"
            | "net.id"
            | "biz.id"
            | "co.uk"
            | "org.uk"
            | "gov.uk"
            | "ac.uk"
            | "co.jp"
            | "ne.jp"
            | "or.jp"
            | "com.au"
            | "net.au"
            | "org.au"
            | "com.br"
            | "com.sg"
            | "com.my"
            | "com.ph"
            | "com.cn"
            | "com.tw"
            | "com.hk"
            | "co.kr"
            | "co.in"
    )
}

fn is_ip_literal(host: &str) -> bool {
    host.starts_with('[')
        || (host.split('.').count() == 4 && host.split('.').all(|p| p.parse::<u8>().is_ok()))
}

fn base_domain(host: &str) -> String {
    let h = host.trim_end_matches('.');
    if h.is_empty() || is_ip_literal(h) {
        return h.to_string();
    }
    let labels: Vec<&str> = h.split('.').collect();
    if labels.len() <= 2 {
        return h.to_string();
    }
    let tail2 = format!("{}.{}", labels[labels.len() - 2], labels[labels.len() - 1]);
    if is_two_label_public_suffix(&tail2) && labels.len() >= 3 {
        format!(
            "{}.{}.{}",
            labels[labels.len() - 3],
            labels[labels.len() - 2],
            labels[labels.len() - 1]
        )
    } else {
        tail2
    }
}

fn host_matches_domain(host: &str, domain: &str) -> bool {
    let h = host.trim_end_matches('.');
    let d = domain.trim_start_matches('.').trim_end_matches('.');
    if h.is_empty() || d.is_empty() {
        return false;
    }
    h == d
        || (h.len() > d.len()
            && h.ends_with(d)
            && h.as_bytes()[h.len() - d.len() - 1] == b'.')
}

fn host_matches_rule_domain(host: &str, rule_domain: &str) -> bool {
    let d = rule_domain.trim().trim_end_matches('.').to_ascii_lowercase();
    if d.is_empty() {
        return false;
    }
    if let Some(prefix) = d.strip_suffix(".*") {
        if prefix.is_empty() {
            return false;
        }
        let h = host.trim_end_matches('.');
        let tld = if h.starts_with(prefix) && h.as_bytes().get(prefix.len()) == Some(&b'.') {
            Some(&h[prefix.len() + 1..])
        } else if let Some(idx) = h.find(&format!(".{prefix}.")) {
            Some(&h[idx + prefix.len() + 2..])
        } else {
            None
        };
        return match tld {
            Some(s) => !s.is_empty() && (!s.contains('.') || is_two_label_public_suffix(s)),
            None => false,
        };
    }
    host_matches_domain(host, &d)
}

fn is_wildcard_pattern(raw_pattern: &str) -> bool {
    let p = raw_pattern.trim();
    p.is_empty()
        || p == "*"
        || p == "|"
        || p == "||"
        || p == "^"
        || p.eq_ignore_ascii_case("|http")
        || p.eq_ignore_ascii_case("|https")
        || p.eq_ignore_ascii_case("|http://")
        || p.eq_ignore_ascii_case("|https://")
        || p == "://"
        || p == "http://"
        || p == "https://"
}

fn parse_simple_host_exception(raw_pattern: &str) -> Option<(String, Option<String>)> {
    let rest = raw_pattern.trim().strip_prefix("||")?;
    let host_end = rest.find(['/', '^', '*']).unwrap_or(rest.len());
    let host = rest[..host_end].trim_end_matches('.').to_ascii_lowercase();
    if host.is_empty()
        || !host.contains('.')
        || host.contains('*')
        || host.contains('?')
        || host.contains('|')
        || host.contains('^')
    {
        return None;
    }

    let tail = &rest[host_end..];
    let path_prefix = if tail.is_empty() || tail == "^" || tail == "/" || tail == "/*" || tail == "/^" {
        None
    } else if tail.starts_with('/') {
        let cleaned = tail.trim_end_matches('^').trim_end_matches('*');
        if cleaned.contains('*') || cleaned.contains('^') || cleaned.contains('?') {
            return None;
        }
        Some(cleaned.to_string())
    } else {
        return None;
    };

    Some((host, path_prefix))
}

fn load_resources_into_engine(engine: &mut Engine, resources_json: &str) {
    if resources_json.trim().is_empty() {
        return;
    }
    if let Ok(resource_list) =
        serde_json::from_str::<Vec<adblock::resources::Resource>>(resources_json)
    {
        engine.use_resources(resource_list);
    }
}

fn split_filter_options(body: &str) -> (&str, Option<&str>) {
    if body.starts_with('/') {
        if let Some(last_slash) = body.rfind('/') {
            if last_slash > 0 {
                let tail = &body[last_slash + 1..];
                if let Some(opts) = tail.strip_prefix('$') {
                    return (&body[..=last_slash], Some(opts));
                }
                return (body, None);
            }
        }
        return (body, None);
    }

    if let Some(dollar_idx) = body.rfind('$') {
        (&body[..dollar_idx], Some(&body[dollar_idx + 1..]))
    } else {
        (body, None)
    }
}

fn is_cosmetic_or_html_rule(line: &str) -> bool {
    line.contains("##")
        || line.contains("#@#")
        || line.contains("#?#")
        || line.contains("#@?#")
        || line.contains("#%#")
        || line.contains("#$#")
        || line.contains("#@$#")
        || line.contains("$$")
}

/// Mengekstrak aturan `$popup` / `$all` (beserta exception `@@` terkait) menjadi:
/// 1) `popup` rule text untuk `adblock::Engine` (3.600+ aturan domain/path), dan
/// 2) `WildcardPopupMatcher` untuk aturan `*` / kosong / `|http` yang diabaikan `adblock 0.13.6`.
fn extract_popup_rules(rules_text: &str) -> (String, usize, WildcardPopupMatcher) {
    let mut out = String::new();
    let mut count = 0usize;
    let mut wildcard_matcher = WildcardPopupMatcher::default();

    for raw_line in rules_text.lines() {
        let trimmed = raw_line.trim();
        if trimmed.is_empty() || trimmed.starts_with('!') || trimmed.starts_with('[') {
            continue;
        }
        if is_cosmetic_or_html_rule(trimmed) {
            continue;
        }

        let (is_exception, body) = if let Some(rest) = trimmed.strip_prefix("@@") {
            (true, rest)
        } else {
            (false, trimmed)
        };

        let (raw_pattern, opts_opt) = split_filter_options(body);
        let Some(opts_str) = opts_opt else {
            // Exception polos (`@@||domain.com^`) ikut dibawa agar tidak kalah oleh `$popup`.
            if is_exception && !raw_pattern.is_empty() {
                out.push_str(trimmed);
                out.push('\n');
                count += 1;
                if let Some((host, path_prefix)) = parse_simple_host_exception(raw_pattern) {
                    wildcard_matcher.exceptions.push(PopupExceptionRule {
                        target_host: Some(host),
                        path_prefix,
                        ..Default::default()
                    });
                }
            }
            continue;
        };

        let mut has_popup = false;
        let mut has_negated_popup = false;
        let mut has_all = false;
        let mut has_document = false;
        let mut has_badfilter = false;
        let mut has_important = false;
        let mut has_method = false;
        let mut third_party: Option<bool> = None;
        let mut source_matcher = DomainMatcher::default();
        let mut to_matcher = DomainMatcher::default();
        let mut denyallow: Vec<String> = Vec::new();
        let mut kept_opts: Vec<&str> = Vec::new();

        for raw_opt in opts_str.split(',') {
            let opt = raw_opt.trim();
            if opt.is_empty() {
                continue;
            }
            let lower = opt.to_ascii_lowercase();
            match lower.as_str() {
                "popup" => has_popup = true,
                "~popup" => has_negated_popup = true,
                "all" => has_all = true,
                "document" | "doc" | "main_frame" => has_document = true,
                "badfilter" => {
                    has_badfilter = true;
                    kept_opts.push(opt);
                }
                "important" => {
                    has_important = true;
                    kept_opts.push(opt);
                }
                "third-party" | "3p" | "~first-party" | "~1p" | "strict3p" => {
                    third_party = Some(true);
                    kept_opts.push(opt);
                }
                "first-party" | "1p" | "~third-party" | "~3p" | "strict1p" => {
                    third_party = Some(false);
                    kept_opts.push(opt);
                }
                "match-case" | "~match-case" => {
                    kept_opts.push(opt);
                }
                _ if lower.starts_with("domain=") => {
                    source_matcher.parse_pipe_list(&opt[7..]);
                    kept_opts.push(opt);
                }
                _ if lower.starts_with("from=") => {
                    source_matcher.parse_pipe_list(&opt[5..]);
                    kept_opts.push(opt);
                }
                _ if lower.starts_with("to=") => {
                    to_matcher.parse_pipe_list(&opt[3..]);
                    kept_opts.push(opt);
                }
                _ if lower.starts_with("denyallow=") => {
                    for d in opt[10..].split('|') {
                        let clean = d.trim().to_ascii_lowercase();
                        if !clean.is_empty() {
                            denyallow.push(clean);
                        }
                    }
                    kept_opts.push(opt);
                }
                _ if lower.starts_with("method=") => {
                    has_method = true;
                    kept_opts.push(opt);
                }
                _ => {}
            }
        }

        if has_negated_popup {
            continue;
        }
        let include = if is_exception {
            has_popup || has_all || has_document
        } else {
            has_popup || has_all
        };
        if !include {
            continue;
        }

        if is_wildcard_pattern(raw_pattern) {
            if has_badfilter || has_method {
                continue;
            }
            if is_exception {
                if !source_matcher.is_empty() || !to_matcher.is_empty() {
                    wildcard_matcher.exceptions.push(PopupExceptionRule {
                        target_host: None,
                        path_prefix: None,
                        third_party,
                        source: source_matcher,
                        to: to_matcher,
                    });
                }
            } else if !source_matcher.include.is_empty() || !to_matcher.include.is_empty() {
                // Hanya masukkan wildcard block jika dibatasi `domain=`/`from=`/`to=` positif
                wildcard_matcher.blocks.push(WildcardPopupRule {
                    third_party,
                    source: source_matcher,
                    to: to_matcher,
                    denyallow,
                    important: has_important,
                });
            }
            continue;
        }

        if is_exception && !has_badfilter && !has_method {
            if let Some((host, path_prefix)) = parse_simple_host_exception(raw_pattern) {
                wildcard_matcher.exceptions.push(PopupExceptionRule {
                    target_host: Some(host),
                    path_prefix,
                    third_party,
                    source: source_matcher,
                    to: to_matcher,
                });
            }
        }

        out.push_str(raw_pattern);
        if is_exception {
            let line = if kept_opts.is_empty() {
                format!("@@{raw_pattern}\n")
            } else {
                format!("@@{raw_pattern}${}\n", kept_opts.join(","))
            };
            // Hapus raw_pattern yang sudah terlanjur di-push sebelum format @@
            out.truncate(out.len() - raw_pattern.len());
            out.push_str(&line);
        } else {
            if !kept_opts.is_empty() {
                out.push('$');
                out.push_str(&kept_opts.join(","));
            }
            out.push('\n');
        }
        count += 1;
    }

    (out, count, wildcard_matcher)
}

fn build_bundle_from_rules(rules_str: String, resources_json: Option<&str>) -> EngineBundle {
    let (popup_rules, _, wildcard_popup) = extract_popup_rules(&rules_str);
    let mut main = Engine::new_with_list_text(rules_str);
    if let Some(res) = resources_json {
        load_resources_into_engine(&mut main, res);
    }
    let popup = if popup_rules.is_empty() {
        Engine::default()
    } else {
        Engine::new_with_list_text(popup_rules)
    };
    EngineBundle {
        main,
        popup,
        wildcard_popup,
    }
}

fn serialize_bundle(bundle: &EngineBundle) -> Vec<u8> {
    let main_bytes = bundle.main.serialize();
    let popup_bytes = bundle.popup.serialize();
    let wildcard_bytes =
        serde_json::to_vec(&bundle.wildcard_popup).unwrap_or_else(|_| b"{}".to_vec());
    let mut out = Vec::with_capacity(
        SERIALIZED_MAGIC.len() + 12 + main_bytes.len() + popup_bytes.len() + wildcard_bytes.len(),
    );
    out.extend_from_slice(SERIALIZED_MAGIC);
    out.extend_from_slice(&(main_bytes.len() as u32).to_le_bytes());
    out.extend_from_slice(&main_bytes);
    out.extend_from_slice(&(popup_bytes.len() as u32).to_le_bytes());
    out.extend_from_slice(&popup_bytes);
    out.extend_from_slice(&(wildcard_bytes.len() as u32).to_le_bytes());
    out.extend_from_slice(&wildcard_bytes);
    out
}

fn deserialize_bundle(bytes: &[u8]) -> Option<EngineBundle> {
    if bytes.len() < SERIALIZED_MAGIC.len() + 12
        || &bytes[..SERIALIZED_MAGIC.len()] != SERIALIZED_MAGIC
    {
        return None;
    }

    let mut offset = SERIALIZED_MAGIC.len();
    let main_len = u32::from_le_bytes(bytes[offset..offset + 4].try_into().ok()?) as usize;
    offset += 4;
    let main_end = offset.checked_add(main_len)?;
    if main_end.checked_add(8)? > bytes.len() {
        return None;
    }
    let main_slice = &bytes[offset..main_end];
    offset = main_end;

    let popup_len = u32::from_le_bytes(bytes[offset..offset + 4].try_into().ok()?) as usize;
    offset += 4;
    let popup_end = offset.checked_add(popup_len)?;
    if popup_end.checked_add(4)? > bytes.len() {
        return None;
    }
    let popup_slice = &bytes[offset..popup_end];
    offset = popup_end;

    let wildcard_len = u32::from_le_bytes(bytes[offset..offset + 4].try_into().ok()?) as usize;
    offset += 4;
    let wildcard_end = offset.checked_add(wildcard_len)?;
    if wildcard_end != bytes.len() {
        return None;
    }
    let wildcard_slice = &bytes[offset..wildcard_end];

    let mut main = Engine::default();
    main.deserialize(main_slice).ok()?;
    let mut popup = Engine::default();
    popup.deserialize(popup_slice).ok()?;
    let wildcard_popup: WildcardPopupMatcher = serde_json::from_slice(wildcard_slice).ok()?;

    Some(EngineBundle {
        main,
        popup,
        wildcard_popup,
    })
}

fn should_block_bundle(
    bundle: &EngineBundle,
    url: &str,
    source: &str,
    req_type: &str,
    method: &str,
) -> bool {
    let req = match adblock::request::Request::new(url, source, req_type, method) {
        Ok(r) => r,
        Err(_) => return false,
    };

    let mut blocked = bundle.main.check_network_request(&req).should_block();
    if !blocked && req_type.eq_ignore_ascii_case("popup") {
        if let Ok(doc_req) = adblock::request::Request::new(url, source, "document", method) {
            blocked = bundle.popup.check_network_request(&doc_req).should_block()
                || bundle.main.check_network_request(&doc_req).should_block();
        }
        if !blocked {
            blocked = bundle.wildcard_popup.should_block(url, source);
        }
    }
    blocked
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

    let res_opt: Option<String> = env.get_string(&resources_json).ok().map(Into::into);
    let bundle = build_bundle_from_rules(rules_str, res_opt.as_deref());

    let boxed = Box::new(Mutex::new(bundle));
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

    let mut bundle = match deserialize_bundle(&bytes) {
        Some(b) => b,
        None => return 0,
    };

    if let Ok(res_str) = env.get_string(&resources_json) {
        let res_str: String = res_str.into();
        load_resources_into_engine(&mut bundle.main, &res_str);
    }

    let boxed = Box::new(Mutex::new(bundle));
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
    let mutex = unsafe { &*(engine_ptr as *const Mutex<EngineBundle>) };
    let bundle = match mutex.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };
    let serialized = serialize_bundle(&bundle);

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

    let mutex = unsafe { &*(engine_ptr as *const Mutex<EngineBundle>) };
    let bundle = match mutex.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };

    if should_block_bundle(&bundle, &url_str, &source_str, &type_str, &method_str) {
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

    let mutex = unsafe { &*(engine_ptr as *const Mutex<EngineBundle>) };
    let bundle = match mutex.lock() {
        Ok(guard) => guard,
        Err(poisoned) => poisoned.into_inner(),
    };

    let resources = bundle.main.url_cosmetic_resources(&url_str);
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
            let _ = Box::from_raw(engine_ptr as *mut Mutex<EngineBundle>);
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
        let bundle = build_bundle_from_rules(rules.to_string(), None);
        let serialized = serialize_bundle(&bundle);
        assert!(!serialized.is_empty());

        let deserialized = deserialize_bundle(&serialized).unwrap();
        assert!(should_block_bundle(
            &deserialized,
            "https://doubleclick.net/ad.js",
            "https://example.com",
            "script",
            "GET",
        ));

        let cosmetic = deserialized
            .main
            .url_cosmetic_resources("https://example.com");
        assert!(cosmetic.hide_selectors.contains(".ad-container"));

        let _ = deserialized.main.url_cosmetic_resources("about:blank");
        let _ = deserialized.main.url_cosmetic_resources("");
        let _ = deserialized
            .main
            .url_cosmetic_resources("data:text/html,test");
    }

    #[test]
    fn test_popup_bundle_and_serialization() {
        let rules = "
||evil-popup.example^$popup
||script-or-popup.example^$script,popup,third-party
||evil-doc.example^$document
||evil-plain.example^
||not-popup.example^$~popup
*$popup,third-party,domain=video-site.example
$popup,3p,domain=video-site.com,denyallow=cdn-safe.com
@@||allowed-popup.example^$popup,domain=video-site.example
@@*$popup,domain=whitelisted-site.com
*$popup,third-party
example.com##a[href*=\"$popup\"]
/^https:\\/\\/regex-site\\.example\\/popup$/
";
        let bundle = build_bundle_from_rules(rules.to_string(), None);
        let serialized = serialize_bundle(&bundle);
        let restored = deserialize_bundle(&serialized).unwrap();

        // Format cache lama (tanpa header SZABV3) harus ditolak agar otomatis rebuild
        assert!(deserialize_bundle(&restored.main.serialize()).is_none());

        // $popup reguler
        assert!(should_block_bundle(
            &restored,
            "https://evil-popup.example/jump",
            "https://video-site.example/watch",
            "popup",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://evil-popup.example/jump",
            "https://video-site.example/watch",
            "main_frame",
            "GET",
        ));

        // $script,popup,third-party
        assert!(should_block_bundle(
            &restored,
            "https://script-or-popup.example/x",
            "https://video-site.example/watch",
            "popup",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://script-or-popup.example/x",
            "https://video-site.example/watch",
            "main_frame",
            "GET",
        ));

        // $document, plain, ~popup
        assert!(should_block_bundle(
            &restored,
            "https://evil-doc.example/x",
            "https://video-site.example/watch",
            "main_frame",
            "GET",
        ));
        assert!(should_block_bundle(
            &restored,
            "https://evil-plain.example/x",
            "https://video-site.example/watch",
            "popup",
            "GET",
        ));
        // Pakai source lain (bukan video-site.example) agar tidak tertangkap aturan
        // `*$popup,third-party,domain=video-site.example` yang memang memblokir semua popup 3p.
        let not_popup_in_popup_engine = {
            let doc_req = adblock::request::Request::new(
                "https://not-popup.example/x",
                "https://other-site.example/watch",
                "document",
                "GET",
            )
            .unwrap();
            restored.popup.check_network_request(&doc_req).should_block()
                || restored.wildcard_popup.should_block(
                    "https://not-popup.example/x",
                    "https://other-site.example/watch",
                )
        };
        assert!(
            !not_popup_in_popup_engine,
            "~popup tidak boleh masuk ke popup engine atau wildcard matcher"
        );
        let not_popup_combined = should_block_bundle(
            &restored,
            "https://not-popup.example/x",
            "https://other-site.example/watch",
            "popup",
            "GET",
        );
        println!("~popup on other-site (combined main+popup): blocked={not_popup_combined}");

        // Wildcard *$popup,third-party,domain=video-site.example
        assert!(should_block_bundle(
            &restored,
            "https://random-rotator.example/ad",
            "https://video-site.example/watch",
            "popup",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://video-site.example/ep2",
            "https://video-site.example/watch",
            "popup",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://random-rotator.example/ad",
            "https://other-site.example/page",
            "popup",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://random-rotator.example/ad",
            "https://video-site.example/watch",
            "main_frame",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://allowed-popup.example/player",
            "https://video-site.example/watch",
            "popup",
            "GET",
        ));

        // Wildcard $popup,3p,domain=video-site.com,denyallow=cdn-safe.com
        assert!(should_block_bundle(
            &restored,
            "https://rotator.com/go",
            "https://sub.video-site.com/watch",
            "popup",
            "GET",
        ));
        assert!(!should_block_bundle(
            &restored,
            "https://cdn-safe.com/embed",
            "https://sub.video-site.com/watch",
            "popup",
            "GET",
        ));

        // Unscoped wildcard *$popup,third-party tidak boleh ikut memblokir situs lain
        assert!(!should_block_bundle(
            &restored,
            "https://legit-target.com/page",
            "https://whitelisted-site.com/page",
            "popup",
            "GET",
        ));

        let (extracted, count, matcher) = extract_popup_rules(rules);
        assert!(!extracted.contains("regex-site"));
        assert!(!extracted.contains("##"));
        println!(
            "Fixture extracted: engine_rules={count}, wildcard_blocks={}, wildcard_exceptions={}",
            matcher.blocks.len(),
            matcher.exceptions.len()
        );

        if let Ok(combined) = std::fs::read_to_string("../app/src/main/assets/adblock_rules.txt") {
            let (_, asset_count, asset_matcher) = extract_popup_rules(&combined);
            println!(
                "Assets extracted: engine_rules={asset_count}, wildcard_blocks={}, wildcard_exceptions={}",
                asset_matcher.blocks.len(),
                asset_matcher.exceptions.len()
            );
            for (i, wb) in asset_matcher.blocks.iter().enumerate() {
                println!("  wildcard_block[{i}]: {:?}", wb);
            }
        }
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

        let bundle = build_bundle_from_rules(rules.to_string(), Some(resources));
        let cosmetic = bundle.main.url_cosmetic_resources("https://example.com");
        assert!(!cosmetic.injected_script.is_empty());

        let actual_resources =
            std::fs::read_to_string("../app/src/main/assets/resources.json").unwrap();
        let actual_bundle = build_bundle_from_rules(rules.to_string(), Some(&actual_resources));
        let cosmetic2 = actual_bundle
            .main
            .url_cosmetic_resources("https://example.com");
        assert!(!cosmetic2.injected_script.is_empty());

        if let Ok(combined) = std::fs::read_to_string("../app/src/main/assets/adblock_rules.txt") {
            let start = std::time::Instant::now();
            let bundle = build_bundle_from_rules(combined.clone(), Some(&actual_resources));
            println!(
                "Parsed {} rules in {:?}",
                combined.lines().count(),
                start.elapsed()
            );
            let ser_start = std::time::Instant::now();
            let serialized = serialize_bundle(&bundle);
            println!(
                "Serialized bundle size: {} bytes in {:?}",
                serialized.len(),
                ser_start.elapsed()
            );
            let deser_start = std::time::Instant::now();
            let mut deser_bundle = deserialize_bundle(&serialized).unwrap();
            load_resources_into_engine(&mut deser_bundle.main, &actual_resources);
            println!("Deserialized bundle in {:?}", deser_start.elapsed());
        }
    }
}