use std::{env, fs, path::Path};
fn main() {
    let args: Vec<_> = env::args().collect();
    assert_eq!(args.len(), 3, "pack filters_dir assets_dir");
    for (slot, name) in ["easylist", "easylistspanish", "easyprivacy"]
        .iter()
        .enumerate()
    {
        let input = fs::read_to_string(Path::new(&args[1]).join(format!("{name}.txt"))).unwrap();
        let data = bruma::compile(slot, input).expect("list validation failed");
        assert!(bruma::install(slot, &data));
        println!("{name} · {} bytes", data.len());
        fs::write(Path::new(&args[2]).join(format!("rules-{name}.dat")), data).unwrap();
    }
    let site = "https://example.org/";
    assert_eq!(
        bruma::classify(
            "https://www.hotjar.com/archivo.js",
            site,
            "script",
            "GET",
            3
        ),
        2
    );
    assert_eq!(
        bruma::classify(
            "https://www.hotjar.com/archivo.js",
            site,
            "script",
            "GET",
            1
        ),
        0
    );
    assert_eq!(
        bruma::classify(
            "https://example.org/banner-publicidad-prueba.jpg",
            site,
            "image",
            "GET",
            2
        ),
        0
    );
}
