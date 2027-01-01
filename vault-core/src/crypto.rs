use argon2::{Algorithm, Argon2, Params, Version};
use chacha20poly1305::{
    aead::{Aead, KeyInit},
    XChaCha20Poly1305, XNonce,
};
use rand::{rngs::OsRng, RngCore};
use zeroize::Zeroizing;

const MAGIC: &[u8; 4] = b"VLT\x01";
const SALT_LEN: usize = 16;
const NONCE_LEN: usize = 24;

pub fn derive_key(password: &[u8], salt: &[u8; SALT_LEN]) -> Result<Zeroizing<[u8; 32]>, String> {
    let mut key = Zeroizing::new([0u8; 32]);
    let params = Params::new(65536, 3, 4, Some(32)).map_err(|e| e.to_string())?;
    let argon2 = Argon2::new(Algorithm::Argon2id, Version::V0x13, params);
    argon2
        .hash_password_into(password, salt, key.as_mut())
        .map_err(|e| e.to_string())?;
    Ok(key)
}

pub fn seal_vault(plaintext: &[u8], password: &[u8]) -> Result<Vec<u8>, String> {
    let mut salt = [0u8; SALT_LEN];
    let mut nonce_bytes = [0u8; NONCE_LEN];
    OsRng.fill_bytes(&mut salt);
    OsRng.fill_bytes(&mut nonce_bytes);

    let key = derive_key(password, &salt)?;
    let cipher = XChaCha20Poly1305::new(key.as_ref().into());
    let ciphertext = cipher
        .encrypt(XNonce::from_slice(&nonce_bytes), plaintext)
        .map_err(|_| "加密失败".to_string())?;

    let mut out = Vec::with_capacity(4 + SALT_LEN + NONCE_LEN + ciphertext.len());
    out.extend_from_slice(MAGIC);
    out.extend_from_slice(&salt);
    out.extend_from_slice(&nonce_bytes);
    out.extend_from_slice(&ciphertext);
    Ok(out)
}

pub fn open_vault(blob: &[u8], password: &[u8]) -> Result<Zeroizing<Vec<u8>>, String> {
    if blob.len() < 4 + SALT_LEN + NONCE_LEN + 16 || &blob[0..4] != MAGIC {
        return Err("无效的 .vault 备份文件格式".to_string());
    }
    let salt: [u8; SALT_LEN] = blob[4..20].try_into().unwrap();
    let nonce_bytes: [u8; NONCE_LEN] = blob[20..44].try_into().unwrap();
    let ciphertext = &blob[44..];

    let key = derive_key(password, &salt)?;
    let cipher = XChaCha20Poly1305::new(key.as_ref().into());
    let plaintext = cipher
        .decrypt(XNonce::from_slice(&nonce_bytes), ciphertext)
        .map_err(|_| "主密码错误或文件已损坏".to_string())?;

    Ok(Zeroizing::new(plaintext))
}
