// SPDX-License-Identifier: GPL-3.0-or-later
// Debugging (.github/workflows/boot-debug.yml): copied into metal2vulkan-validation/examples.
// The intrinsic census of a metallib's functions: the calls the decoder keeps as unknown
// intrinsics, by callee name. `census LIB.metallib [FUNCTION...]`: for a function named, also
// the lines of its IR that make or use an unknown intrinsic's result, the declarations they
// call and the types they name (no other part of the function).
use std::collections::BTreeSet;

use metal2vulkan_air::bitcode::decode;
use metal2vulkan_air::budget::{Budget, Meter};
use metal2vulkan_air::container::{parse, Library};
use metal2vulkan_air::ir::print::print;
use metal2vulkan_validation::bitcode_audit::intrinsic_census;

fn tokens(line: &str, sigil: char) -> Vec<String> {
    let mut out = Vec::new();
    let b: Vec<char> = line.chars().collect();
    let mut i = 0;
    while i < b.len() {
        if b[i] == sigil {
            let mut j = i + 1;
            while j < b.len() && (b[j].is_ascii_alphanumeric() || b[j] == '_') {
                j += 1;
            }
            if j > i + 1 {
                out.push(b[i..j].iter().collect());
            }
            i = j;
        } else {
            i += 1;
        }
    }
    out
}

fn has_token(line: &str, tok: &str) -> bool {
    line.match_indices(tok).any(|(at, _)| {
        !line[at + tok.len()..].starts_with(|c: char| c.is_ascii_alphanumeric() || c == '_')
    })
}

fn excerpt(text: &str, unknown: &BTreeSet<String>) {
    let lines: Vec<&str> = text.lines().collect();
    let decls: Vec<&str> = lines.iter().copied().filter(|l| l.starts_with("declare ")).collect();
    let mut shown: BTreeSet<usize> = BTreeSet::new();
    for name in unknown {
        let Some(decl) = decls.iter().find(|l| l.contains(&format!("\"{name}\""))) else {
            continue;
        };
        let Some(f) = tokens(decl, '@').into_iter().next() else { continue };
        for (i, l) in lines.iter().enumerate() {
            if !l.starts_with("  ") || !has_token(l, &f) {
                continue;
            }
            shown.insert(i);
            if let Some(res) = l.trim_start().split(" = ").next().filter(|r| r.starts_with('%')) {
                for (k, u) in lines.iter().enumerate() {
                    if u.starts_with("  ") && has_token(u, res) {
                        shown.insert(k);
                    }
                }
            }
        }
    }
    let mut fs = BTreeSet::new();
    let mut ts = BTreeSet::new();
    for &i in &shown {
        fs.extend(tokens(lines[i], '@'));
        ts.extend(tokens(lines[i], '%').into_iter().filter(|t| t.starts_with("%t")));
    }
    for d in &decls {
        if tokens(d, '@').first().is_some_and(|f| fs.contains(f)) {
            ts.extend(tokens(d, '%').into_iter().filter(|t| t.starts_with("%t")));
            println!("    {d}");
        }
    }
    for l in &lines {
        if let Some(t) = l.split(" = type ").next().filter(|t| ts.contains(*t) && l.contains(" = type ")) {
            let _ = t;
            println!("    {l}");
        }
    }
    for &i in &shown {
        println!("    {}", lines[i]);
    }
}

fn main() {
    let mut args = std::env::args().skip(1);
    let path = args.next().expect("census LIB.metallib [FUNCTION...]");
    let want: Vec<String> = args.collect();
    let bytes = std::fs::read(&path).expect("read");
    let Ok(Library::Metallib(lib)) = parse(&bytes) else {
        println!("{path}: not a metallib");
        return;
    };
    for f in &lib.functions {
        if !want.is_empty() && !want.iter().any(|w| w == f.name) {
            continue;
        }
        let mut meter = Meter::new(&Budget::with_deadline(None));
        match decode(f.bitcode, &mut meter) {
            Ok(d) => {
                let c = intrinsic_census(&d);
                if !c.unknown.is_empty() || !want.is_empty() {
                    println!("{path}: {}: unknown {:?}", f.name, c.unknown);
                }
                if !want.is_empty() {
                    excerpt(&print(&d.module), &c.unknown.keys().cloned().collect());
                }
            }
            Err(e) => println!("{path}: {}: decode error {e}", f.name),
        }
    }
}
