// Use the saved interface language once the worker sends its initial state.
pub fn labels(state: &serde_json::Value) -> impl Fn(&'static str, &'static str, &'static str) -> &'static str {
    let language = state["config"]["locale"]
        .as_str()
        .map(str::to_owned)
        .unwrap_or_else(|| std::env::var("DICTATE_UI_LANG").unwrap_or_default());
    move |ru, en, tt| match language.as_str() {
        "tt" => tt,
        "en" => en,
        _ => ru,
    }
}
