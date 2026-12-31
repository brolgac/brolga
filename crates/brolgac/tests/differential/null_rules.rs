//! What the null check takes from annotations of any library, from generated code, `assert`,
//! Guava's tests and a module's mark, and what a build prints of its warnings. Each rule has
//! methods that must be reported beside methods that must not.

use std::{
    collections::BTreeSet,
    fs,
    path::{Path, PathBuf},
    process::{Command, Output},
};

use brolga_frontend::FindingKind;
use tempfile::TempDir;

use super::{binaries, check_strict, class_files, compile};
use crate::common::{
    CachedJavac, javac_command, jspecify_annotations_cp, runtime_staticlib, stdlib_classes,
    stdlib_dir,
};

/// Writes each source under `dir` at its path.
fn write(dir: &Path, sources: &[(&str, &str)]) -> Vec<PathBuf> {
    sources
        .iter()
        .map(|(name, text)| {
            let path = dir.join(name);
            fs::create_dir_all(path.parent().expect("a folder")).expect("folders");
            fs::write(&path, text).expect("source writes");
            path
        })
        .collect()
}

/// The methods with a finding in the check of `sources`, as `Class.method`. Classes under
/// `com/google/` are left out of what is checked where `without_guava` says so.
fn reported_in(sources: &[(&str, &str)], without_guava: bool) -> BTreeSet<String> {
    let dir = TempDir::new().expect("source folder");
    let out = compile(&write(dir.path(), sources), &[]);
    if without_guava {
        for file in class_files(out.path()) {
            if file.starts_with(out.path().join("com/google")) {
                fs::remove_file(file).expect("a class file is removed");
            }
        }
    }
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&["app".to_owned()]),
    )
    .expect("check runs");
    report
        .program_classes
        .iter()
        .flat_map(|class| {
            class
                .methods
                .iter()
                // Without Guava its calls are findings of another kind.
                .filter(|method| {
                    method.findings.iter().any(|f| {
                        matches!(
                            f.kind,
                            FindingKind::NullDereference { .. }
                                | FindingKind::NullForNonNull { .. }
                        )
                    })
                })
                .map(|method| {
                    let class = class.class.rsplit(['/', '.']).next().expect("a name");
                    format!("{class}.{}", method.name)
                })
        })
        .collect()
}

fn names(names: &[&str]) -> BTreeSet<String> {
    names.iter().map(|&name| name.to_owned()).collect()
}

const MARKED: (&str, &str) = (
    "app/package-info.java",
    "@org.jspecify.annotations.NullMarked package app;",
);

/// Another library's annotations: one kept for run time, one only in the class file, and one
/// that may stand on a declaration and on a type.
const OTHERS: [(&str, &str); 4] = [
    (
        "other/Nullable.java",
        "package other; import java.lang.annotation.*;
         @Retention(RetentionPolicy.RUNTIME)
         @Target({ElementType.METHOD, ElementType.FIELD, ElementType.PARAMETER})
         public @interface Nullable {}",
    ),
    (
        "kept/Nullable.java",
        "package kept; import java.lang.annotation.*;
         @Target({ElementType.METHOD, ElementType.FIELD, ElementType.PARAMETER})
         public @interface Nullable {}",
    ),
    (
        "both/Nullable.java",
        "package both; import java.lang.annotation.*;
         @Target({ElementType.METHOD, ElementType.FIELD, ElementType.PARAMETER,
             ElementType.TYPE_USE})
         public @interface Nullable {}",
    ),
    (
        "other/Names.java",
        "package other; public final class Names {
         public @interface NotNull {} public @interface CheckForNull {}
         public @interface NullableType {} public @interface IsNullable {}
         public @interface SQLNullable {}
         public @interface Nullable {} }",
    ),
];

#[test]
fn a_nullable_of_any_library_counts_as_jspecifys() {
    let mut sources = OTHERS.to_vec();
    sources.extend([
        MARKED,
        (
            "lib/Unmarked.java",
            "package lib; public class Unmarked {
             public static @other.Nullable String find() { return null; }
             public static @kept.Nullable String seek() { return null; }
             public static void take(@kept.Nullable String s) {}
             public static String plain() { return \"\"; } }",
        ),
        (
            "app/Main.java",
            "package app; import java.util.*;
             public class Main {
               static @other.Nullable String runtime() { return null; }
               static @kept.Nullable String classFile() { return null; }
               static @other.Names.Nullable String nested() { return null; }
               static @both.Nullable String both() { return null; }
               static @other.Names.CheckForNull String checkFor() { return \"\"; }
               static @other.Names.NullableType String nullableType() { return \"\"; }
               static @other.Names.IsNullable String isNullable() { return \"\"; }
               static @other.Names.SQLNullable String sqlNullable() { return \"\"; }
               static void takesNotNull(@other.Names.NotNull String s) {}
               static void takes(@kept.Nullable String s) {}
               static void takesRuntime(@other.Nullable String s, int n) {}

               static void runtimeResult() { runtime().length(); }
               static void classFileResult() { classFile().length(); }
               static void nestedResult() { nested().length(); }
               static void bothResult() { both().length(); }
               static void unmarkedResult() { lib.Unmarked.find().length(); }
               static void unmarkedClassFileResult() { lib.Unmarked.seek().length(); }
               static void otherNames() {
                 checkFor().length(); nullableType().length(); isNullable().length();
                 sqlNullable().length(); }
               static void otherNameAsArgument() { takesNotNull(null); }
               static void nullArguments() {
                 takes(null); takesRuntime(null, 1); lib.Unmarked.take(null); }
               static void unannotatedUnmarked() { lib.Unmarked.plain().length(); }

               void runtimeParameter(@other.Nullable String s) { s.length(); }
               static void classFileParameter(int n, @kept.Nullable String s) { s.length(); }
               static void arrayParameter(@other.Nullable String[] a) { int n = a.length; }
               static void varargs(@other.Nullable String... a) { int n = a.length; }

               static @other.Nullable String field;
               static @kept.Nullable String kept;
               static void runtimeField() { field.length(); }
               static void classFileField() { kept.length(); }

               static @other.Nullable String @org.jspecify.annotations.Nullable [] mixed = {};
               static void mixedArray() { int n = mixed.length; }

               static @other.Nullable String[] declared = {\"\"};
               static void declaredArray() { int n = declared.length; }
               static void declaredElement() {
                 String[] a = declared; if (a != null) a[0].length(); }

               static @both.Nullable String[] either = {\"\"};
               static @both.Nullable int[] numbers = {1};
               static String @both.Nullable [] written = {\"\"};
               static @both.Nullable String @both.Nullable [] twice = {\"\"};
               static void eitherArray() { int n = either.length; }
               static void eitherElement() {
                 String[] a = either; if (a != null) a[0].length(); }
               static void eitherArrayTakesNull() { either = null; }
               static void eitherElementTakesNull() {
                 String[] a = either; if (a != null) a[0] = null; }
               static void primitiveArray() { int n = numbers.length; }
               static void writtenOnArray() { int n = written.length; }
               static void twiceArray() { int n = twice.length; }

               static @other.Nullable Map.Entry<String, String> entry;
               static void nestedType() { entry.getKey(); }
             }",
        ),
        (
            "app/Inner.java",
            "package app; public class Inner {
               class In { In(@other.Nullable String s, int n) { s.length(); }
                          In(@kept.Nullable String s, int n, String t) { t.length(); } }
               void passes() { new In(null, 1); new In(null, 1, \"\"); }
               void passesNullToTheOther() { new In(\"\", 1, null); }
             }",
        ),
        (
            "app/Kind.java",
            "package app; public enum Kind {
               A(null, \"\");
               Kind(@other.Nullable String s, String t) { s.length(); t.length(); }
             }",
        ),
        (
            "app/Local.java",
            "package app; public class Local {
               static void make(String captured) {
                 class Holds { Holds(@kept.Nullable String s, String t) {
                   s.length(); captured.length(); t.length(); } }
                 new Holds(null, \"\");
               }
             }",
        ),
        (
            "app/Rec.java",
            "package app; public record Rec(@other.Nullable String a, @kept.Nullable String b,
                 String c) {
               static void reads(Rec r) { r.a().length(); }
               static void readsTheSecond(Rec r) { r.b().length(); }
               static void readsTheThird(Rec r) { r.c().length(); }
               static void makes() { new Rec(null, null, \"\"); }
             }",
        ),
    ]);
    assert_eq!(
        reported_in(&sources, false),
        names(&[
            "Main.runtimeResult",
            "Main.classFileResult",
            "Main.nestedResult",
            "Main.bothResult",
            "Main.unmarkedResult",
            "Main.unmarkedClassFileResult",
            "Main.otherNameAsArgument",
            "Main.runtimeParameter",
            "Main.classFileParameter",
            "Main.arrayParameter",
            "Main.varargs",
            "Main.runtimeField",
            "Main.classFileField",
            "Main.mixedArray",
            "Main.declaredArray",
            "Main.writtenOnArray",
            "Main.twiceArray",
            "Main.nestedType",
            "Inner$In.<init>",
            "Inner.passesNullToTheOther",
            "Kind.<init>",
            "Local$1Holds.<init>",
            "Rec.reads",
            "Rec.readsTheSecond",
        ])
    );
}

#[test]
fn nothing_is_reported_in_generated_code_and_its_declarations_count() {
    let reported = reported_in(
        &[
            MARKED,
            (
                "lombok/Generated.java",
                "package lombok; public @interface Generated {}",
            ),
            (
                "tool/Generated.java",
                "package tool; @java.lang.annotation.Retention(
                 java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Generated {}",
            ),
            (
                "tool/NotGenerated.java",
                "package tool; public @interface NotGenerated {}",
            ),
            (
                "tool/SQLGenerated.java",
                "package tool; public @interface SQLGenerated {}",
            ),
            (
                "app/Main.java",
                "package app; import org.jspecify.annotations.Nullable;
                 import java.util.function.Supplier;
                 public class Main {
                   static @Nullable String none;
                   @lombok.Generated static void method() { none.length(); }
                   @tool.Generated static void runtimeMethod() { none.length(); }
                   @tool.NotGenerated static void handWritten() { none.length(); }
                   @tool.SQLGenerated static void endsAlike() { none.length(); }
                   static void beside() { none.length(); }
                   @lombok.Generated static void lambdas() {
                     Runnable r = () -> { Runnable s = () -> none.length(); none.length(); };
                   }
                   @lombok.Generated static void classes() {
                     new Object() { void inAnonymous() { none.length(); } };
                     class InMethod { void inLocal() { none.length(); } }
                   }
                   static void handWrittenLambda() { Runnable r = () -> none.length(); }
                   @lombok.Generated static @Nullable String find() { return null; }
                   @lombok.Generated static void take(String s) {}
                   static void readsGenerated() { find().length(); }
                   static void passesNullToGenerated() { take(null); }
                 }",
            ),
            (
                "app/Whole.java",
                "package app; import org.jspecify.annotations.Nullable;
                 @lombok.Generated public class Whole {
                   static @Nullable String none;
                   Whole() { none.length(); }
                   void method() { none.length(); Runnable r = () -> none.length(); }
                   static class Nested { void inNested() { none.length(); } }
                   static { none.length(); }
                 }",
            ),
            (
                "app/Constructors.java",
                "package app; import org.jspecify.annotations.Nullable;
                 public class Constructors {
                   static @Nullable String none;
                   @lombok.Generated Constructors() {
                     none.length();
                     Runnable r = () -> none.length();
                     new Object() { void inConstructorsClass() { none.length(); } };
                   }
                   Constructors(int n) { Runnable r = () -> none.length(); }
                 }",
            ),
        ],
        false,
    );
    assert_eq!(
        reported,
        names(&[
            "Main.handWritten",
            "Main.endsAlike",
            "Main.beside",
            "Main.lambda$handWrittenLambda$0",
            "Main.readsGenerated",
            "Main.passesNullToGenerated",
            "Constructors.lambda$new$1",
        ])
    );
}

#[test]
fn what_an_assert_says_holds_after_it() {
    let reported = reported_in(
        &[
            MARKED,
            (
                "app/Main.java",
                "package app; import org.jspecify.annotations.Nullable;
                 import java.util.*;
                 public class Main {
                   @Nullable String f;
                   final Map<String, String> map = new HashMap<>();
                   static @Nullable String make() { return null; }
                   void local(@Nullable String x) { assert x != null; x.length(); }
                   void both(@Nullable String a, @Nullable String b) {
                     assert a != null && b != null : \"two\"; a.length(); b.length(); }
                   void type(@Nullable Object x) { assert x instanceof String; x.hashCode(); }
                   void binding(@Nullable Object x) {
                     assert x instanceof String s && s.length() > 0; x.hashCode(); }
                   void field() { assert f != null; f.length(); }
                   void never(@Nullable String x) {
                     if (x == null) { assert false; } x.length(); }
                   void asked(String k) { assert map.containsKey(k); map.get(k).length(); }
                   static void sure(@Nullable Object x) { assert x != null; }
                   void helper(@Nullable String x) { sure(x); x.length(); }
                   boolean reads() { return f == null || f.length() > 0; }
                   void callReads() { assert reads() && f != null; f.length(); }
                   void callFillsAnother() { assert fillOther() && f != null; f.length(); }
                   void askedAfterRead(String k) {
                     assert !map.isEmpty() && map.containsKey(k); map.get(k).length(); }

                   void either(@Nullable String a, @Nullable String b) {
                     assert a != null || b != null; a.length(); }
                   void otherValue(@Nullable String a, @Nullable String b) {
                     assert a != null; b.length(); }
                   void onOnePath(@Nullable String a, boolean p) {
                     if (p) { assert a != null; } a.length(); }
                   void beforeIt(@Nullable String a) { a.length(); assert a != null; }
                   void inMessage(@Nullable String a) { assert a != null : a.length(); }
                   void callAfter() { assert f != null; forget(); f.length(); }
                   void forget() { f = null; }
                   void assignsLocal() {
                     String y = null; assert (y = \"a\") != null; y.length(); }
                   void assignsParameter(@Nullable String y) {
                     assert (y = \"a\") != null; y.length(); }
                   void assignsField() { f = null; assert (f = \"a\") != null; f.length(); }
                   boolean fill() { f = \"a\"; return true; }
                   boolean fillOther() { other = \"a\"; return true; }
                   @Nullable String other;
                   void callFills() { assert fill() && f != null; f.length(); }
                   void callFillsOnOnePath(boolean p) {
                     assert p && fill() && f != null || f != null; f.length(); }
                   void classFills() { assert Fills.n > 0 && held != null; held.length(); }
                   static class Fills { static int n = fill();
                     static int fill() { held = \"a\"; return 1; } }
                   boolean put(String k) { map.put(k, \"b\"); return true; }
                   void callPuts(String k) {
                     assert put(k) && map.containsKey(k); map.get(k).length(); }
                   void putsAndAsks(String k) {
                     assert map.put(k, \"b\") == null && map.containsKey(k);
                     map.get(k).length(); }
                   void puts() {
                     String k = \"a\";
                     assert map.putIfAbsent(k, \"b\") == null; map.get(k).length(); }
                   void initializes() {
                     if (held != null) {
                       assert Holder.n > 0; int n = Holder.n; held.length(); } }
                   void initializesLater() {
                     assert Later.n > 0;
                     if (held != null) { int n = Later.n; held.length(); } }
                   static @Nullable String held = \"\";
                   static class Later { static int n = drop();
                     static int drop() { held = null; return 1; } }
                   static class Holder { static int n = drop();
                     static int drop() { held = null; return 1; } }
                 }",
            ),
            (
                "app/Faces.java",
                "package app; import org.jspecify.annotations.Nullable;
                 public interface Faces {
                   static void local(@Nullable String x) { assert x != null; x.length(); }
                   default void other(@Nullable String x) { assert x != null : x; x.length(); }
                   static void unasserted(@Nullable String x) { x.length(); }
                 }",
            ),
            (
                "app/Own.java",
                "package app; import org.jspecify.annotations.Nullable;
                 public class Own {
                   static final boolean $assertionsDisabled = Boolean.parseBoolean(\"true\");
                   static void notJavacs(@Nullable String x) {
                     if (!$assertionsDisabled) { if (x == null) return; }
                     x.length();
                   }
                 }",
            ),
        ],
        false,
    );
    assert_eq!(
        reported,
        names(&[
            "Main.either",
            "Main.otherValue",
            "Main.onOnePath",
            "Main.beforeIt",
            "Main.inMessage",
            "Main.callAfter",
            "Main.assignsLocal",
            "Main.assignsParameter",
            "Main.assignsField",
            "Main.callFills",
            "Main.callFillsOnOnePath",
            "Main.classFills",
            "Main.callPuts",
            "Main.putsAndAsks",
            "Main.puts",
            "Main.initializes",
            "Main.initializesLater",
            "Faces.unasserted",
            "Own.notJavacs",
        ])
    );
}

/// `javac` never writes this: another class's flag, which it marks as its own work.
#[test]
fn another_classs_assertion_flag_does_not_count() {
    use ristretto_classfile::{ClassFile, FieldAccessFlags};
    let dir = TempDir::new().expect("source folder");
    let sources = [
        MARKED,
        (
            "app/Other.java",
            "package app; public class Other {
             static final boolean $assertionsDisabled = Boolean.parseBoolean(\"true\"); }",
        ),
        (
            "app/Main.java",
            "package app; import org.jspecify.annotations.Nullable;
             public class Main { static void use(@Nullable String x) {
               if (!Other.$assertionsDisabled) { if (x == null) return; }
               x.length(); } }",
        ),
    ];
    let out = compile(&write(dir.path(), &sources), &[]);
    let path = out.path().join("app/Other.class");
    let bytes = fs::read(&path).expect("the class reads");
    let mut other = ClassFile::from_slice(&bytes).expect("the class parses");
    other.fields[0].access_flags |= FieldAccessFlags::SYNTHETIC;
    let mut changed = Vec::new();
    other.to_bytes(&mut changed).expect("the class writes");
    fs::write(&path, changed).expect("the class is replaced");
    let report = check_strict(
        &binaries(out.path()),
        stdlib_classes(),
        Some(&["app".to_owned()]),
    )
    .expect("check runs");
    let text = report.format_text();
    assert_eq!(text.matches("error[NullDereference]").count(), 1, "{text}");
}

#[test]
fn guavas_tests_for_null_are_tests_of_their_first_argument() {
    let sources = [
        MARKED,
        // Declarations that would refuse a null argument, were they asked about the first.
        (
            "com/google/common/base/package-info.java",
            "@org.jspecify.annotations.NullMarked package com.google.common.base;",
        ),
        (
            "com/google/common/base/Preconditions.java",
            "package com.google.common.base; public final class Preconditions {
             public static <T> T checkNotNull(T t) { return t; }
             public static <T> T checkNotNull(T t, Object message) { return t; }
             public static <T> T checkNotNull(T t, String message, Object... args) { return t; }
             public static <T> T checkNotNull(T t, String message, char c) { return t; }
             public static <T> T checkNotNull(T t, String message, int a, long b) { return t; }
             public static void checkArgument(Object o) {} }",
        ),
        (
            "com/google/common/base/Verify.java",
            "package com.google.common.base; public final class Verify {
             public static <T> T verifyNotNull(T t) { return t; }
             public static <T> T verifyNotNull(T t, String message, Object... args) { return t; }
             }",
        ),
        (
            "app/Preconditions.java",
            "package app; public final class Preconditions {
             public static void checkNotNull(@org.jspecify.annotations.Nullable Object o) {}
             public static Object checkNotNull(
                 @org.jspecify.annotations.Nullable Object o, int n) { return \"\"; } }",
        ),
        (
            "app/Main.java",
            "package app; import org.jspecify.annotations.Nullable;
             import com.google.common.base.Verify;
             import static com.google.common.base.Preconditions.*;
             public class Main {
               @Nullable String f;
               static @Nullable String find() { return null; }
               void one(@Nullable String x) {
                 com.google.common.base.Preconditions.checkNotNull(x); x.length(); }
               void message(@Nullable String x) {
                 com.google.common.base.Preconditions.checkNotNull(x, \"m\"); x.length(); }
               void template(@Nullable String x) {
                 com.google.common.base.Preconditions.checkNotNull(x, \"%s\", 1); x.length(); }
               void character(@Nullable String x) {
                 com.google.common.base.Preconditions.checkNotNull(x, \"%s\", 'c');
                 x.length(); }
               void primitives(@Nullable String x) {
                 com.google.common.base.Preconditions.checkNotNull(x, \"%s\", 1, 2L);
                 x.length(); }
               void result() {
                 com.google.common.base.Preconditions.checkNotNull(find()).length(); }
               void verify(@Nullable String x) { Verify.verifyNotNull(x); x.length(); }
               void verified() { Verify.verifyNotNull(find(), \"m\").length(); }
               void field() {
                 com.google.common.base.Preconditions.checkNotNull(f); f.length(); }

               void second(@Nullable String x, String y) {
                 com.google.common.base.Preconditions.checkNotNull(y, x); x.length(); }
               void otherCheck(@Nullable String x) { checkArgument(\"\"); x.length(); }
               void ownClass(@Nullable String x) { Preconditions.checkNotNull(x); x.length(); }
               void ownResult(@Nullable String x) {
                 Preconditions.checkNotNull(x, 1); x.length(); }
               void elements(@Nullable String[] a) {
                 com.google.common.base.Preconditions.checkNotNull(a)[0].length(); }
               void before(@Nullable String x) {
                 x.length(); com.google.common.base.Preconditions.checkNotNull(x); }
             }",
        ),
    ];
    let reported = names(&[
        "Main.second",
        "Main.otherCheck",
        "Main.ownClass",
        "Main.ownResult",
        "Main.elements",
        "Main.before",
    ]);
    assert_eq!(reported_in(&sources, false), reported);
    // Without Guava each call of it throws, so only what doesn't come after one can run.
    assert_eq!(
        reported_in(&sources, true),
        names(&["Main.ownClass", "Main.ownResult", "Main.before"])
    );
}

/// Compiles `sources` into `classes`, a folder.
fn javac_into(dir: &Path, classes: &str, sources: &[(&str, &str)]) {
    let paths = write(&dir.join(format!("{classes}-src")), sources);
    let javac = javac_command()
        .arg("-cp")
        .arg(jspecify_annotations_cp())
        .arg("-d")
        .arg(dir.join(classes))
        .args(paths)
        .cached_output()
        .expect("javac runs");
    assert!(
        javac.status.success(),
        "{}",
        String::from_utf8_lossy(&javac.stderr)
    );
}

fn brolgac(dir: &Path, arguments: &[&str]) -> Output {
    Command::new(env!("CARGO_BIN_EXE_brolgac"))
        .current_dir(dir)
        .args(arguments)
        .arg("--stdlib")
        .arg(stdlib_dir())
        .arg("--runtime")
        .arg(runtime_staticlib())
        .output()
        .expect("compiler runs")
}

fn output(run: &Output) -> String {
    format!(
        "{}{}",
        String::from_utf8_lossy(&run.stdout),
        String::from_utf8_lossy(&run.stderr)
    )
}

/// A class of package `name` that dereferences a nullable field, in the method `use`.
fn uses(name: &str, before: &str) -> (String, String) {
    (
        format!("{name}/Uses.java"),
        format!(
            "package {name}; {before} public class Uses {{
             static @org.jspecify.annotations.Nullable String held;
             public static void use() {{ held.length(); }} }}"
        ),
    )
}

#[test]
fn a_mark_on_a_module_marks_the_classes_of_its_folder_or_jar() {
    let dir = TempDir::new().expect("a temporary folder");
    let marked = [
        uses("plain", ""),
        uses("off", "@org.jspecify.annotations.NullUnmarked"),
        uses("offpackage", ""),
    ];
    let mut sources: Vec<(&str, &str)> = marked
        .iter()
        .map(|(name, text)| (name.as_str(), text.as_str()))
        .collect();
    sources.extend([
        (
            "module-info.java",
            "@org.jspecify.annotations.NullMarked module m {
             requires static org.jspecify; exports plain; }",
        ),
        (
            "marked/Marked.java",
            "package marked; @org.jspecify.annotations.NullMarked public class Marked {}",
        ),
        (
            "offpackage/package-info.java",
            "@org.jspecify.annotations.NullUnmarked package offpackage;",
        ),
    ]);
    // `--module-path` takes the annotations, which have no module of their own, as one.
    let paths = write(&dir.path().join("src"), &sources);
    let annotations = dir.path().join("org.jspecify.jar");
    let jar = |arguments: &[&str]| {
        let run = Command::new("jar")
            .current_dir(dir.path())
            .args(arguments)
            .status()
            .expect("jar runs");
        assert!(run.success(), "jar {arguments:?}");
    };
    jar(&[
        "--create",
        "--file",
        "org.jspecify.jar",
        "-C",
        jspecify_annotations_cp().to_str().expect("a UTF-8 path"),
        ".",
    ]);
    let javac = javac_command()
        .arg("--module-path")
        .arg(&annotations)
        .arg("-d")
        .arg(dir.path().join("classes"))
        .args(&paths)
        .cached_output()
        .expect("javac runs");
    assert!(
        javac.status.success(),
        "{}",
        String::from_utf8_lossy(&javac.stderr)
    );
    let beside = uses("beside", "");
    javac_into(
        dir.path(),
        "unmarked",
        &[(beside.0.as_str(), beside.1.as_str())],
    );
    javac_into(
        dir.path(),
        "main",
        &[(
            "Main.java",
            "public class Main { public static void main(String[] args) {} }",
        )],
    );
    fs::write(
        dir.path().join("brolga.toml"),
        "[null-safety]\nlevel = \"error\"\npackages = [\"plain\", \"off\", \"offpackage\", \"beside\"]\n",
    )
    .expect("project writes");

    let findings = |class_path: &str| {
        let report = output(&brolgac(
            dir.path(),
            &["-cp", class_path, "--check", "--format=json"],
        ));
        ["plain", "off", "offpackage", "beside"]
            .into_iter()
            .filter(|name| report.contains(&format!("\"class\": \"{name}/Uses\",\n")))
            .filter(|name| report.contains(&format!("the nullable field {name}.Uses.held")))
            .collect::<Vec<_>>()
    };
    assert_eq!(findings("classes:unmarked"), ["plain"], "a folder");
    jar(&["--create", "--file", "m.jar", "-C", "classes", "."]);
    assert_eq!(findings("m.jar:unmarked"), ["plain"], "a jar");

    // The same classes with the module's descriptor under `META-INF/versions/9` alone, which
    // counts in a multi-release jar, as `java` reads it there.
    let versioned = dir.path().join("versioned/META-INF/versions/9");
    fs::create_dir_all(&versioned).expect("folders");
    fs::rename(
        dir.path().join("classes/module-info.class"),
        versioned.join("module-info.class"),
    )
    .expect("the descriptor moves");
    fs::write(dir.path().join("manifest"), "Multi-Release: true\n").expect("manifest writes");
    jar(&[
        "--create",
        "--file",
        "multi.jar",
        "--manifest",
        "manifest",
        "-C",
        "classes",
        ".",
        "-C",
        "versioned",
        "META-INF",
    ]);
    jar(&[
        "--create",
        "--file",
        "single.jar",
        "-C",
        "classes",
        ".",
        "-C",
        "versioned",
        "META-INF",
    ]);
    assert_eq!(findings("multi.jar:unmarked"), ["plain"], "multi-release");
    assert_eq!(
        findings("single.jar:unmarked"),
        [""; 0],
        "not multi-release"
    );

    // One that can't be read marks nothing.
    fs::write(
        dir.path().join("classes/module-info.class"),
        [0xCA, 0xFE, 0xBA, 0xBE, 0, 0, 0, 69],
    )
    .expect("a cut-off class file writes");
    assert_eq!(findings("classes:unmarked"), [""; 0], "unreadable");

    // Neither does an ordinary class under the descriptor's name.
    fs::copy(
        dir.path().join("classes/marked/Marked.class"),
        dir.path().join("classes/module-info.class"),
    )
    .expect("the class copies");
    assert_eq!(findings("classes:unmarked"), [""; 0], "an ordinary class");

    // A build takes the mark as the check does.
    fs::copy(
        versioned.join("module-info.class"),
        dir.path().join("classes/module-info.class"),
    )
    .expect("the descriptor copies");
    fs::write(
        dir.path().join("Start.java"),
        "public class Start { public static void main(String[] args) { plain.Uses.use(); } }",
    )
    .expect("source writes");
    let javac = javac_command()
        .args(["-cp", "classes", "-d", "main", "Start.java"])
        .current_dir(dir.path())
        .status()
        .expect("javac runs");
    assert!(javac.success());
    let build = brolgac(
        dir.path(),
        &["-cp", "classes:main", "--main", "Start", "-o", "start"],
    );
    assert!(!build.status.success(), "{}", output(&build));
    assert!(
        output(&build).contains("plain.Uses.held"),
        "{}",
        output(&build)
    );
}

/// A program whose `main` reaches `count` methods that each dereference a nullable value.
fn many(count: usize) -> String {
    let methods: String = (0..count)
        .map(|n| {
            format!(
                "static void m{n:02}(@org.jspecify.annotations.Nullable String s) {{ s.length(); }}\n"
            )
        })
        .collect();
    let calls: String = (0..count)
        .rev()
        .map(|n| format!("m{n:02}(\"\"); "))
        .collect();
    format!(
        "@org.jspecify.annotations.NullMarked public class Main {{\n{methods}
         public static void main(String[] args) {{ {calls} System.out.println(\"ran\"); }} }}"
    )
}

/// The methods of [`many`] that `text` shows a warning for, in its order.
fn shown(text: &str) -> Vec<String> {
    text.lines()
        .filter(|line| line.contains("warning[NullDereference]"))
        .map(|line| {
            let at = line.find("Main.m").expect("a warning names its method");
            line[at + 5..at + 8].to_owned()
        })
        .collect()
}

#[test]
fn a_build_says_nothing_by_default_and_prints_ten_of_many_null_warnings() {
    for (count, rest) in [
        (10, None),
        (
            11,
            Some("1 more null safety warning: --check in place of -o lists it too"),
        ),
        (
            23,
            Some("13 more null safety warnings: --check in place of -o lists them all"),
        ),
    ] {
        let dir = TempDir::new().expect("a temporary folder");
        javac_into(dir.path(), "classes", &[("Main.java", &many(count))]);
        let arguments = ["-cp", "classes", "--main", "Main"];
        let with = |more: &[&str]| {
            let run = brolgac(dir.path(), &[&arguments[..], more].concat());
            (run.status.success(), output(&run))
        };
        let expected: Vec<String> = (0..count).map(|n| format!("m{n:02}")).collect();

        for run in [
            &["-o", "main"][..],
            &["--check"],
            &["--check", "--format=json"],
        ] {
            let (passed, text) = with(run);
            assert!(passed && !text.contains("NullDereference"), "{text}");
        }

        fs::write(
            dir.path().join("brolga.toml"),
            "[null-safety]\nlevel = \"warn\"\n",
        )
        .expect("project writes");
        let (built, text) = with(&["-o", "main"]);
        assert!(built, "{text}");
        assert_eq!(shown(&text), expected[..count.min(10)], "{text}");
        match rest {
            Some(line) => assert!(text.contains(line), "{text}"),
            None => assert!(!text.contains("more null safety"), "{text}"),
        }
        let (ran, text) = with(&["--run"]);
        assert!(ran && text.contains("ran"), "{text}");
        assert_eq!(shown(&text).len(), count.min(10), "{text}");
        assert_eq!(
            text.contains("--check in place of --run lists"),
            rest.is_some(),
            "{text}"
        );

        // What the line says is so: `--check` in place of `-o`, or of `--run`, lists every
        // one, in the same order.
        let (checked, text) = with(&["--check"]);
        assert!(checked, "{text}");
        assert_eq!(shown(&text), expected, "{text}");
        let (_, json) = with(&["-o", "main", "--format=json"]);
        assert_eq!(json.matches("\"NullDereference\"").count(), count, "{json}");

        fs::write(
            dir.path().join("brolga.toml"),
            "[null-safety]\nlevel = \"error\"\n",
        )
        .expect("project writes");
        let (built, text) = with(&["-o", "main"]);
        assert!(!built, "{text}");
        assert_eq!(
            text.matches("error[NullDereference]").count(),
            count,
            "{text}"
        );
        assert!(!text.contains("more null safety"), "{text}");
    }
}
