//! EVOLVA CORE. Kotlin talks to this through JNI with JSON strings.
pub mod brain;
pub mod language;

use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;

pub fn handle(input: &str) -> String {
    serde_json::to_string(&brain::plan(input)).unwrap_or_else(|e| format!("{{\"error\":\"{e}\"}}"))
}

#[no_mangle]
pub extern "system" fn Java_dz_bil_evolva_Core_handle<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    input: JString<'a>,
) -> jstring {
    let text: String = match env.get_string(&input) {
        Ok(s) => s.into(),
        Err(_) => String::new(),
    };
    env.new_string(handle(&text))
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}
