mod crypto;
mod vault;

use jni::objects::{JByteArray, JClass, JString};
use jni::sys::jbyteArray;
use jni::JNIEnv;
use vault::VaultDatabase;

#[no_mangle]
pub extern "system" fn Java_com_vault_core_NativeVault_sealVault<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    json_data: JString<'local>,
    password: JString<'local>,
) -> jbyteArray {
    let json_str: String = match env.get_string(&json_data) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let pass_str: String = match env.get_string(&password) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    match crypto::seal_vault(json_str.as_bytes(), pass_str.as_bytes()) {
        Ok(sealed) => env
            .byte_array_from_slice(&sealed)
            .map(|arr| arr.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(err) => {
            let _ = env.throw_new("java/lang/IllegalArgumentException", err);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vault_core_NativeVault_openVault<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    blob: JByteArray<'local>,
    password: JString<'local>,
) -> jbyteArray {
    let raw_bytes = match env.convert_byte_array(&blob) {
        Ok(b) => b,
        Err(_) => return std::ptr::null_mut(),
    };
    let pass_str: String = match env.get_string(&password) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    match crypto::open_vault(&raw_bytes, pass_str.as_bytes()) {
        Ok(plain) => env
            .byte_array_from_slice(&plain)
            .map(|arr| arr.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(err) => {
            let _ = env.throw_new("java/lang/SecurityException", err);
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_vault_core_NativeVault_mergeVaultJson<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    local_json: JString<'local>,
    incoming_json: JString<'local>,
) -> jbyteArray {
    let local_s: String = match env.get_string(&local_json) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let inc_s: String = match env.get_string(&incoming_json) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    let mut local_db: VaultDatabase = serde_json::from_str(&local_s).unwrap_or_default();
    let inc_db: VaultDatabase = match serde_json::from_str(&inc_s) {
        Ok(db) => db,
        Err(e) => {
            let _ = env.throw_new("java/lang/IllegalArgumentException", e.to_string());
            return std::ptr::null_mut();
        }
    };

    local_db.merge_from(inc_db);
    let merged_json = serde_json::to_vec(&local_db).unwrap_or_default();
    env.byte_array_from_slice(&merged_json)
        .map(|arr| arr.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
