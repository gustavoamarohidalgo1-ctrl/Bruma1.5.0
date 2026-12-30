use super::*;

fn fixture() -> Engines {
    [
        Some(engine_for("||ads.example^$script\n@@||ads.example/ok.js$script\n||both.example^\n##.banner\nnews.example##.sponsor\ndocs.example#@#.banner".into())),
        Some(engine_for("@@||ads.example/es.js$script\n||spanish.example^\nportal.example#@#.banner".into())),
        Some(engine_for("||metric.example^$third-party\n||both.example^\n##.tracker".into()))
    ]
}
const SOURCE: &str = "https://news.example/";

fn hit(set: &Engines, url: &str, kind: &str, mask: i32) -> i32 {
    decision(set, &Request::new(url, SOURCE, kind, "GET").unwrap(), mask)
}

#[test]
fn policies_and_cross_list_exceptions() {
    let engines = fixture();
    for mask in 0..4 {
        assert_eq!(
            hit(&engines, "https://ads.example/a.js", "script", mask),
            mask & ADS
        );
        assert_eq!(
            hit(&engines, "https://spanish.example/a.js", "script", mask),
            mask & ADS
        );
        assert_eq!(
            hit(&engines, "https://ads.example/ok.js", "script", mask),
            0
        );
        assert_eq!(
            hit(&engines, "https://ads.example/es.js", "script", mask),
            0
        );
        assert_eq!(hit(&engines, "https://ads.example/img", "image", mask), 0);
        assert_eq!(
            hit(&engines, "https://metric.example/cnt", "image", mask),
            mask & TRACKERS
        );
        assert_eq!(
            hit(&engines, "https://both.example/cnt", "image", mask),
            if mask & TRACKERS != 0 {
                TRACKERS
            } else {
                mask & ADS
            }
        );
        let first_party = Request::new(
            "https://metric.example/count",
            "https://metric.example/",
            "image",
            "GET",
        )
        .unwrap();
        assert_eq!(decision(&engines, &first_party, mask), 0);
    }
}
#[test]
fn styles_respect_policy_and_exceptions() {
    let e = fixture();
    let input = r#"[["tracker","banner"],[]]"#;
    let ads = cosmetic(&e, SOURCE, input, ADS, true);
    assert!(ads.contains(".banner") && ads.contains(".sponsor") && !ads.contains(".tracker"));
    assert_eq!(
        cosmetic(&e, SOURCE, input, TRACKERS, true),
        r#"[".tracker"]"#
    );
    for site in ["https://docs.example/", "https://portal.example/"] {
        assert!(!cosmetic(&e, site, input, 3, true).contains(".banner"));
    }
    assert!(cosmetic(&e, SOURCE, "[[],[]]", 3, true).contains(".sponsor"));
    assert_eq!(cosmetic(&e, SOURCE, "[[],[]]", 3, false), "[]");
    assert_eq!(cosmetic(&e, SOURCE, input, 0, true), "[]");
}
#[test]
fn previous_size_boundary_and_selector_count() {
    let css = (0..900).map(|n| format!("##.s{n}\n")).collect::<String>() + "##.ad-slot";
    let engines = [Some(engine_for(css)), None, None];
    let mut classes: Vec<String> = (0..900).map(|n| format!("s{n}")).collect();
    classes.push("ad-slot".into());
    let short = serde_json::to_string(&(classes.clone(), Vec::<String>::new())).unwrap();
    for length in [49151, 49152, 49153, 70000] {
        let mut data = short.clone();
        data.push_str(&" ".repeat(length - short.len()));
        let actual: Vec<String> =
            serde_json::from_str(&cosmetic(&engines, SOURCE, &data, ADS, true)).unwrap();
        assert_eq!(actual.len(), 901);
        assert!(actual.contains(&".ad-slot".into()));
    }
}
#[test]
fn pause_only_the_requested_category_and_reject_invalid_styles() {
    let rules = [
        Some(engine_for(
            "||ads.example^\n||admetric.example^\n##.advert\n@@||admetric.example/photo^$image"
                .to_string(),
        )),
        Some(engine_for(
            "||ads.example/force.js$important\n@@||ads.example^$script".to_string(),
        )),
        Some(engine_for(
            "||admetric.example^\n@@||admetric.example/ok^$image\n##.analytics".to_string(),
        )),
    ];
    assert_eq!(
        hit(&rules, "https://admetric.example/one", "image", 3),
        TRACKERS
    );
    assert_eq!(
        hit(&rules, "https://admetric.example/photo", "image", 3),
        TRACKERS
    );
    assert_eq!(hit(&rules, "https://admetric.example/ok", "image", 3), ADS);
    assert_eq!(hit(&rules, "https://ads.example/normal.js", "script", 3), 0);
    assert_eq!(
        hit(&rules, "https://ads.example/force.js", "script", 3),
        ADS
    );
    assert_eq!(cosmetic(&rules, SOURCE, "not json", 3, false), "[]");
    assert_eq!(cosmetic(&rules, SOURCE, &"x".repeat(524289), 3, true), "[]");
    assert_eq!(
        cosmetic(&rules, SOURCE, r#"[["analytics","advert"],[]]"#, ADS, false),
        r#"[".advert"]"#
    );
}

#[test]
fn independent_updates_and_parallel_reads() {
    let ads = compile(0, "||ad.doubleclick.net^\n||ads.example^".into()).unwrap();
    let privacy = compile(2, "||www.google-analytics.com^\n||metric.example^".into()).unwrap();
    assert!(install(0, &ads) && install(2, &privacy));
    assert!(!install(0, &ads[..ads.len() / 2]));
    assert!(!install(1, &privacy));
    assert!(compile(1, "||ads.example^".into()).is_none());
    let tasks: Vec<_> = (0..8)
        .map(|_| {
            std::thread::spawn(|| {
                for _ in 0..75 {
                    assert_eq!(
                        classify("https://ads.example/a.js", SOURCE, "script", "GET", 3),
                        ADS
                    );
                    assert_eq!(
                        classify("https://metric.example/a.js", SOURCE, "script", "GET", 3),
                        TRACKERS
                    );
                }
            })
        })
        .collect();
    for _ in 0..20 {
        assert!(install(0, &ads));
    }
    for t in tasks {
        t.join().unwrap();
    }
}
