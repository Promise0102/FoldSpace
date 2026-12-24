//! Android owns framework objects. The state machines and decisions live here.
//! Each process loads its own copy. Never pass pointers across a Binder boundary.
mod client;
mod host;
mod overlay;
mod posture;
mod render;
mod workspace;

#[no_mangle]
pub extern "system" fn Java_com_mkf_foldspace_NativeLoader_abiVersion(
    _: jni::JNIEnv,
    _: jni::objects::JClass,
) -> jni::sys::jint {
    1
}
