fn main() {
    println!("cargo:rerun-if-changed=src");
    println!("cargo:rerun-if-changed=uniffi.toml");
    uniffi_bindgen_kotlin_jni::generate_scaffolding();
}
