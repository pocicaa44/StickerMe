fn main() {
    uniffi::generate_scaffolding("src/sticker_core.udl").unwrap_or_else(|_| {
        // If using procedural macros, generate scaffolding can be empty or handled by macro
    });
}
