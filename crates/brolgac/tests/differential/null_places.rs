//! Null marks in every place that a class file can hold them.
use super::{binaries, check_whole, compile, workspace_root};
use brolga_frontend::{CodeStatus, NullTables, Nullness};
use ristretto_classfile::{
    ClassFile,
    attributes::{Attribute, TargetPath, TargetType, TypeAnnotation},
};

fn fixture() -> tempfile::TempDir {
    compile(
        &[workspace_root().join("tests/nullmarks-places/NullPlaces.java")],
        &[],
    )
}
fn tables(bytes: &[Vec<u8>]) -> NullTables {
    check_whole(bytes, &["app"])
        .expect("the check returns a report")
        .null_tables
        .expect("marks are present")
}
fn class<'a>(
    tables: &'a NullTables,
    prefix: &str,
    suffix: &str,
) -> (&'a String, &'a brolga_frontend::ClassNullness) {
    tables
        .classes
        .iter()
        .find(|(n, _)| n.starts_with(prefix) && n.ends_with(suffix))
        .expect("fixture class exists")
}
fn field(c: &brolga_frontend::ClassNullness, name: &str) -> Nullness {
    c.fields
        .iter()
        .find(|((n, _), _)| n == name)
        .expect("field exists")
        .1
        .as_ref()
        .expect("reference field")
        .nullness()
}
fn method<'a>(
    c: &'a brolga_frontend::ClassNullness,
    name: &str,
) -> &'a brolga_frontend::MethodNullness {
    c.methods
        .iter()
        .find(|(n, _)| n.name == name)
        .expect("method exists")
        .1
}
fn change(bytes: &[Vec<u8>], mut edit: impl FnMut(&mut ClassFile<'_>)) -> Vec<Vec<u8>> {
    bytes
        .iter()
        .map(|b| {
            let mut cf = ClassFile::from_slice(b).expect("class parses");
            edit(&mut cf);
            let mut out = Vec::new();
            cf.to_bytes(&mut out).expect("class writes");
            out
        })
        .collect()
}
fn annotation(
    cf: &mut ClassFile<'_>,
    target: TargetType,
    path: Vec<TargetPath>,
    nonnull: bool,
) -> Attribute {
    let name_index = cf
        .constant_pool
        .add_utf8("RuntimeVisibleTypeAnnotations")
        .expect("attribute name fits");
    let type_index = cf
        .constant_pool
        .add_utf8(if nonnull {
            "Lorg/jspecify/annotations/NonNull;"
        } else {
            "Lorg/jspecify/annotations/Nullable;"
        })
        .expect("annotation name fits");
    Attribute::RuntimeVisibleTypeAnnotations {
        name_index,
        type_annotations: vec![TypeAnnotation {
            target_type: target,
            type_path: path,
            type_index,
            elements: vec![],
        }],
    }
}
fn signature(cf: &mut ClassFile<'_>, text: &str) -> Attribute {
    let name_index = cf
        .constant_pool
        .add_utf8("Signature")
        .expect("attribute name fits");
    let signature_index = cf.constant_pool.add_utf8(text).expect("signature fits");
    Attribute::Signature {
        name_index,
        signature_index,
    }
}
#[test]
fn a_static_initializer_local_has_no_enclosing_instance() {
    let dir = fixture();
    let bytes = binaries(dir.path());
    let t = tables(&bytes);
    let (_, local) = class(&t, "app/StaticInitLocal$", "InClinit");
    assert_eq!(field(local, "self"), Nullness::Nullable);
    assert_eq!(
        method(local, "<init>").parameters[0]
            .as_ref()
            .unwrap()
            .nullness(),
        Nullness::Nullable
    );
    assert_eq!(local.ignored, 0);
}
#[test]
fn local_and_anonymous_lambda_classes_keep_the_lexical_mark() {
    let dir = fixture();
    let bytes = binaries(dir.path());
    let t = tables(&bytes);
    for (host, expected, status) in [
        (
            "MarkedLambdaHost",
            Nullness::Unspecified,
            CodeStatus::Unspecified,
        ),
        ("PlainLambdaHost", Nullness::NonNull, CodeStatus::Checked),
    ] {
        let classes: Vec<_> = t
            .classes
            .iter()
            .filter(|(n, c)| {
                n.starts_with(&format!("app/{host}$")) && c.fields.keys().any(|(n, _)| n == "field")
            })
            .collect();
        assert_eq!(classes.len(), 2);
        for (name, c) in classes {
            assert_eq!(field(c, "field"), expected, "{name}");
            assert_eq!(method(c, "take").code, status, "{name}");
        }
        for b in &bytes {
            let cf = ClassFile::from_slice(b).unwrap();
            if cf
                .class_name()
                .unwrap()
                .to_rust_string()
                .starts_with(&format!("app/{host}$"))
            {
                for attr in &cf.attributes {
                    if let Attribute::EnclosingMethod { method_index, .. } = attr {
                        let (n, _) = cf
                            .constant_pool
                            .try_get_name_and_type(*method_index)
                            .unwrap();
                        eprintln!(
                            "{} enclosed by {}",
                            cf.class_name().unwrap(),
                            cf.constant_pool.try_get_utf8(*n).unwrap()
                        );
                    }
                }
            }
        }
    }
}
#[test]
fn a_dollar_in_a_top_level_name_is_not_an_enclosing_type() {
    let dir = fixture();
    let t = tables(&binaries(dir.path()));
    let c = &t.classes["app/A$B"];
    assert_eq!(field(c, "outer"), Nullness::NonNull);
    assert_eq!(field(c, "inner"), Nullness::Nullable);
}
#[test]
fn an_unknown_enclosing_depth_is_unspecified() {
    let dir = fixture();
    let bytes: Vec<_> = binaries(dir.path())
        .into_iter()
        .filter(|b| {
            ClassFile::from_slice(b)
                .unwrap()
                .class_name()
                .unwrap()
                .to_rust_string()
                != "app/UnknownHost"
        })
        .collect();
    let t = tables(&bytes);
    let (_, c) = class(&t, "app/UnknownHost$", "Hidden");
    assert_eq!(field(c, "self"), Nullness::Unspecified);
}
#[test]
fn a_capture_without_parameter_flags_or_signature_is_unspecified() {
    let dir = fixture();
    let bytes = change(&binaries(dir.path()), |cf| {
        if cf
            .class_name()
            .unwrap()
            .to_rust_string()
            .starts_with("app/PlainCapture$")
        {
            for m in &mut cf.methods {
                m.attributes.retain(|a| {
                    !matches!(
                        a,
                        Attribute::MethodParameters { .. } | Attribute::Signature { .. }
                    )
                });
            }
        }
    });
    let t = tables(&bytes);
    let (_, c) = class(&t, "app/PlainCapture$", "Local");
    let params = &method(c, "<init>").parameters;
    assert_eq!(params.len(), 2);
    assert_eq!(
        params[1].as_ref().unwrap().nullness(),
        Nullness::Unspecified
    );
}
#[test]
fn a_captured_annotation_is_ignored_once() {
    let dir = fixture();
    let bytes = change(&binaries(dir.path()), |cf| {
        if !cf
            .class_name()
            .unwrap()
            .to_rust_string()
            .starts_with("app/GenericCapture$")
        {
            return;
        }
        let ann = annotation(
            cf,
            TargetType::FormalParameter {
                target_type: 0x16,
                formal_parameter_index: 1,
            },
            vec![TargetPath {
                type_path_kind: 0,
                type_argument_index: 0,
            }],
            false,
        );
        let cp = &cf.constant_pool;
        let ctor = cf
            .methods
            .iter_mut()
            .find(|m| cp.try_get_utf8(m.name_index).unwrap() == "<init>")
            .unwrap();
        ctor.attributes
            .retain(|a| !matches!(a, Attribute::MethodParameters { .. }));
        assert!(
            ctor.attributes
                .iter()
                .any(|a| matches!(a, Attribute::Signature { .. }))
        );
        ctor.attributes.push(ann);
    });
    let t = tables(&bytes);
    let (_, c) = class(&t, "app/GenericCapture$", "Local");
    assert_eq!(c.ignored, 1);
}
#[test]
fn a_signature_never_changes_which_descriptor_positions_are_references() {
    let dir = fixture();
    let bytes = change(&binaries(dir.path()), |cf| {
        if cf.class_name().unwrap().to_rust_string() != "app/Damage" {
            return;
        }
        let sig = signature(cf, "(ILjava/lang/String;)V");
        let cp = &cf.constant_pool;
        cf.methods
            .iter_mut()
            .find(|m| cp.try_get_utf8(m.name_index).unwrap() == "take")
            .unwrap()
            .attributes
            .push(sig);
    });
    let t = tables(&bytes);
    let params = &method(&t.classes["app/Damage"], "take").parameters;
    assert!(params[0].is_some());
    assert!(params[1].is_none());
}
#[test]
fn extra_annotation_positions_and_signature_failures_do_not_panic() {
    let dir = fixture();
    let original = binaries(dir.path());
    let deep = format!(
        "{}Ljava/lang/String;{}",
        "Ljava/util/List<".repeat(110),
        ">;".repeat(110)
    );
    for text in [
        "broken".to_owned(),
        "(Ljava/lang/String;)V".to_owned(),
        format!("({deep})V"),
    ] {
        let bytes = change(&original, |cf| {
            if cf.class_name().unwrap().to_rust_string() == "app/Damage" {
                let sig = signature(cf, &text);
                let cp = &cf.constant_pool;
                cf.methods
                    .iter_mut()
                    .find(|m| cp.try_get_utf8(m.name_index).unwrap() == "take")
                    .unwrap()
                    .attributes
                    .push(sig);
            }
        });
        let t = tables(&bytes);
        let params = &method(&t.classes["app/Damage"], "take").parameters;
        assert!(params[0].is_some());
        assert!(params[1].is_none());
    }
}
#[test]
fn duplicate_and_conflicting_type_marks_do_not_leak_to_other_places() {
    let dir = fixture();
    let original = binaries(dir.path());
    for conflict in [false, true] {
        let bytes = change(&original, |cf| {
            if cf.class_name().unwrap().to_rust_string() != "app/Damage" {
                return;
            }
            let index = cf
                .fields
                .iter()
                .position(|f| cf.constant_pool.try_get_utf8(f.name_index).unwrap() == "field")
                .unwrap();
            let nonnull = cf
                .constant_pool
                .add_utf8("Lorg/jspecify/annotations/NonNull;")
                .unwrap();
            for a in &mut cf.fields[index].attributes {
                if let Attribute::RuntimeVisibleTypeAnnotations {
                    type_annotations, ..
                } = a
                {
                    let mut copy = type_annotations[0].clone();
                    if conflict {
                        copy.type_index = nonnull;
                    }
                    type_annotations.push(copy);
                }
            }
        });
        let t = tables(&bytes);
        assert_eq!(
            field(&t.classes["app/Damage"], "field"),
            if conflict {
                Nullness::Unspecified
            } else {
                Nullness::Nullable
            }
        );
    }
}
#[test]
fn impossible_array_paths_make_only_their_type_unspecified() {
    let dir = fixture();
    let original = binaries(dir.path());
    for path in [vec![0, 0], vec![1, 0]] {
        let bytes = change(&original, |cf| {
            if cf.class_name().unwrap().to_rust_string() != "app/Damage" {
                return;
            }
            for f in &mut cf.fields {
                if cf.constant_pool.try_get_utf8(f.name_index).unwrap() == "array" {
                    for a in &mut f.attributes {
                        if let Attribute::RuntimeVisibleTypeAnnotations {
                            type_annotations, ..
                        } = a
                        {
                            type_annotations[0].type_path = path
                                .iter()
                                .map(|k| TargetPath {
                                    type_path_kind: *k,
                                    type_argument_index: 0,
                                })
                                .collect();
                        }
                    }
                }
            }
        });
        let t = tables(&bytes);
        assert_eq!(
            field(&t.classes["app/Damage"], "array"),
            Nullness::Unspecified
        );
        assert_eq!(field(&t.classes["app/Damage"], "field"), Nullness::Nullable);
    }
}
#[test]
fn a_void_return_annotation_is_ignored_but_a_constructor_return_is_a_type_use() {
    let dir = fixture();
    let original = binaries(dir.path());
    for (name, count) in [("empty", 1), ("<init>", 0)] {
        let bytes = change(&original, |cf| {
            if cf.class_name().unwrap().to_rust_string() == "app/Damage" {
                let ann = annotation(cf, TargetType::Empty { target_type: 0x14 }, vec![], false);
                let cp = &cf.constant_pool;
                cf.methods
                    .iter_mut()
                    .find(|m| cp.try_get_utf8(m.name_index).unwrap() == name)
                    .unwrap()
                    .attributes
                    .push(ann);
            }
        });
        let t = tables(&bytes);
        assert_eq!(t.classes["app/Damage"].ignored, count);
    }
}
#[test]
fn varargs_receivers_and_variable_bounds_keep_their_positions() {
    let dir = fixture();
    let t = tables(&binaries(dir.path()));
    let c = &t.classes["app/PositionsMore"];
    assert_eq!(
        method(c, "elements").parameters[0].as_ref().unwrap().levels,
        [Nullness::NonNull, Nullness::Nullable]
    );
    assert_eq!(
        method(c, "root").parameters[0].as_ref().unwrap().levels,
        [Nullness::Nullable, Nullness::NonNull]
    );
    assert!(method(c, "receiver").parameters.is_empty());
    assert_eq!(c.ignored, 0);
    assert_eq!(
        method(c, "bounds").parameters[0]
            .as_ref()
            .unwrap()
            .nullness(),
        Nullness::NonNull
    );
    for parent in ["UnmarkedVariables", "MarkedVariables"] {
        let (_, inner) = class(&t, &format!("app/{parent}$"), "Inner");
        assert_eq!(field(inner, "value"), Nullness::Unspecified);
    }
}
#[test]
fn empty_project_package_lists_and_unknown_keys_are_explicit() {
    let dir = fixture();
    let bytes = binaries(dir.path());
    let none = check_whole(&bytes, &[]).unwrap();
    assert!(
        none.null_tables
            .unwrap()
            .classes
            .values()
            .flat_map(|c| c.methods.values())
            .all(|m| m.code != CodeStatus::Checked)
    );
    let unnamed = check_whole(&bytes, &[""]).unwrap();
    assert!(
        unnamed
            .null_tables
            .unwrap()
            .classes
            .values()
            .flat_map(|c| c.methods.values())
            .all(|m| m.code != CodeStatus::Checked)
    );
    let file = dir.path().join("brolga.toml");
    std::fs::write(&file, "[null-safety]\nunexpected = true\n").unwrap();
    assert!(brolgac::project::load(&file).is_err());
}
#[test]
fn annotation_definition_classes_alone_have_no_marks() {
    let dir = tempfile::TempDir::new().unwrap();
    let source = dir.path().join("Plain.java");
    std::fs::write(
        &source,
        "package app; public class Plain {public static void main(String[] args){}} ",
    )
    .unwrap();
    let mut sources = vec![source];
    let ann = workspace_root().join("tests/annotations");
    super::collect_files_with_ext(&ann, "java", &mut sources);
    let out = compile(&sources, &[]);
    assert!(
        check_whole(&binaries(out.path()), &["app"])
            .unwrap()
            .null_tables
            .is_none()
    );
}
#[test]
fn cyclic_enclosing_and_inner_attributes_are_bounded() {
    let dir = fixture();
    let original = binaries(dir.path());
    let inner = change(&original, |cf| {
        if cf.class_name().unwrap().to_rust_string() == "app/A$B" {
            for a in &mut cf.attributes {
                if let Attribute::InnerClasses { classes, .. } = a {
                    for c in classes {
                        c.outer_class_info_index = c.class_info_index;
                    }
                }
            }
        }
    });
    let t = tables(&inner);
    assert_eq!(field(&t.classes["app/A$B"], "inner"), Nullness::Unspecified);
    let enclosing = change(&original, |cf| {
        if cf
            .class_name()
            .unwrap()
            .to_rust_string()
            .starts_with("app/UnknownHost$")
        {
            for a in &mut cf.attributes {
                if let Attribute::EnclosingMethod {
                    class_index,
                    method_index,
                    ..
                } = a
                {
                    *class_index = cf.this_class;
                    *method_index = 0;
                }
            }
        }
    });
    let t = tables(&enclosing);
    assert!(t.classes.keys().any(|n| n.starts_with("app/UnknownHost$")));
}
#[test]
fn signatures_preserve_field_and_return_reference_kinds() {
    let dir = fixture();
    let original = binaries(dir.path());
    let bytes = change(&original, |cf| {
        if cf.class_name().unwrap().to_rust_string() != "app/Damage" {
            return;
        }
        let primitive = signature(cf, "Ljava/lang/String;");
        let reference = signature(cf, "I");
        let result = signature(cf, "()I");
        for f in &mut cf.fields {
            match cf
                .constant_pool
                .try_get_utf8(f.name_index)
                .unwrap()
                .to_rust_string()
                .as_str()
            {
                "primitive" => f.attributes.push(primitive.clone()),
                "field" => f.attributes.push(reference.clone()),
                _ => {}
            }
        }
        let cp = &cf.constant_pool;
        cf.methods
            .iter_mut()
            .find(|m| cp.try_get_utf8(m.name_index).unwrap() == "give")
            .unwrap()
            .attributes
            .push(result);
    });
    let t = tables(&bytes);
    let c = &t.classes["app/Damage"];
    assert!(
        c.fields
            .iter()
            .find(|((n, _), _)| n == "primitive")
            .unwrap()
            .1
            .is_none()
    );
    assert_eq!(field(c, "field"), Nullness::Nullable);
    assert!(method(c, "give").returns.is_some());
}
#[test]
fn a_split_package_uses_the_first_package_info_for_both_halves() {
    let dir = tempfile::TempDir::new().unwrap();
    let mut halves = Vec::new();
    for (name, mark) in [("First", "NullMarked"), ("Second", "NullUnmarked")] {
        let sub = dir.path().join(name);
        std::fs::create_dir_all(&sub).unwrap();
        let info = sub.join("package-info.java");
        std::fs::write(
            &info,
            format!("@org.jspecify.annotations.{mark} package split;"),
        )
        .unwrap();
        let source = sub.join(format!("{name}.java"));
        std::fs::write(
            &source,
            format!("package split; public class {name} {{public String value;}} "),
        )
        .unwrap();
        halves.push(binaries(compile(&[info, source], &[]).path()));
    }
    for reverse in [false, true] {
        let (first, second) = if reverse {
            (&halves[1], &halves[0])
        } else {
            (&halves[0], &halves[1])
        };
        for duplicate in [false, true] {
            let mut bytes = first.clone();
            bytes.extend(
                second
                    .iter()
                    .filter(|b| {
                        duplicate
                            || !ClassFile::from_slice(b)
                                .unwrap()
                                .class_name()
                                .unwrap()
                                .to_rust_string()
                                .ends_with("package-info")
                    })
                    .cloned(),
            );
            let t = check_whole(&bytes, &["split"])
                .unwrap()
                .null_tables
                .unwrap();
            for name in ["split/First", "split/Second"] {
                assert_eq!(
                    field(&t.classes[name], "value"),
                    if reverse {
                        Nullness::Unspecified
                    } else {
                        Nullness::NonNull
                    },
                    "reverse={reverse} duplicate={duplicate} {name}"
                );
            }
        }
    }
}
