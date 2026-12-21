use std::{env, fs, path::PathBuf};

fn main() {
    let pages = PathBuf::from(env::var_os("CARGO_MANIFEST_DIR").expect("cargo sets it"))
        .join("../../docs/explain");
    println!("cargo:rerun-if-changed={}", pages.display());
    let mut names = Vec::new();
    for entry in fs::read_dir(&pages).expect("explanation pages exist") {
        let path = entry.expect("a page entry reads").path();
        if path.extension().is_some_and(|ext| ext == "md") {
            names.push(
                path.file_stem()
                    .expect("a page has a stem")
                    .to_string_lossy()
                    .to_string(),
            );
        }
    }
    names.sort();
    let mut source = String::from("&[\n");
    for name in names {
        source.push_str(&format!(
            "({name:?}, include_str!(concat!(env!(\"CARGO_MANIFEST_DIR\"), \"/../../docs/explain/{name}.md\"))),\n"
        ));
    }
    source.push_str("]\n");
    fs::write(
        PathBuf::from(env::var_os("OUT_DIR").expect("cargo sets it")).join("explain_pages.rs"),
        source,
    )
    .expect("generated page list writes");
}
