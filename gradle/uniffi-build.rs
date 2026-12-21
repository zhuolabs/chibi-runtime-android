// UniFFI 0.33 uses one hardcoded shared package. Match the Kotlin relocation in Gradle.
fn main() {
    println!("cargo:rerun-if-changed=src");
    println!("cargo:rerun-if-changed=uniffi.toml");
    uniffi_bindgen_kotlin_jni::generate_scaffolding();
    let crate_name = std::env::var("CARGO_PKG_NAME").unwrap();
    let engine = crate_name.split('-').nth(1).unwrap();
    let package = format!("chibi{engine}uniffi");
    let path = std::path::PathBuf::from(std::env::var_os("OUT_DIR").unwrap())
        .join("uniffi_bindgen_kotlin_jni.uniffi.rs");
    let source = std::fs::read_to_string(&path).unwrap();
    let relocated = source
        .replace("Java_uniffi_", &format!("Java_{package}_"))
        .replace("c\"uniffi/", &format!("c\"{package}/"))
        .replace("Luniffi/", &format!("L{package}/"));
    std::fs::write(path, relocated).unwrap();
}
