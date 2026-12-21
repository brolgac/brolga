#!/usr/bin/env python3
"""Writes an IntelliJ project in which the standard library sources resolve against themselves.

`jstdlib/` and `classlib/src/` declare `java.*` types, so a plain IntelliJ module resolves them
against the JDK and reports conflicts. This script writes, into `.idea/`:

  <name>.iml     a Java module whose source roots are the folders the library build compiles plus
                 a folder holding the generated `java.lang.BuildJdk`, with the module's own
                 sources ordered before the JDK
  compiler.xml   the javac options the library build uses for this module, `--patch-module`
                 included
  modules.xml    the module's registration
  misc.xml       only when absent: the project SDK, named after the JDK on PATH

The source roots, the javac flags and the generated class come from `crates/brolgac/src/stdlib.rs`,
which this script reads. The test `idea_project_matches_the_library_build`
(`crates/brolgac/tests/idea.rs`) runs the script and compares its output with the javac run the
build makes, so the two cannot drift.

A file the script did not write is never overwritten: the files it writes carry its marker, and
an existing file without one stops the run before anything is written, unless `--force`.
IntelliJ drops the marker when it saves a file itself; `--force` replaces such a file.

usage: idea.py [--force] [--root DIR] [--idea DIR] [--generated DIR]
       idea.py selftest
"""

import argparse
import html
import pathlib
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

REPO = pathlib.Path(__file__).resolve().parent.parent

STDLIB_RS = pathlib.Path("crates/brolgac/src/stdlib.rs")
CLASS_VERSION_RS = pathlib.Path("crates/brolga-frontend/src/class_version.rs")

# Where the generated class goes, relative to the workspace. `reports/` is ignored by git and is
# not deleted by a build clean, which `target/` is.
GENERATED_DIR = pathlib.Path("reports/idea-generated-sources")

MARKER = "Written by scripts/idea.py"
XML_MARKER = f"<!-- {MARKER}; `just idea` replaces this file. -->"
JAVA_MARKER = f"// {MARKER}; `just idea` replaces this file."


def string_array(source, name):
    """The strings of the Rust constant `name`, an array of string literals."""
    match = re.search(rf"\b{name}: \[&str; \d+\] = \[(.*?)\];", source, re.S)
    assert match, f"stdlib.rs has no string array {name}"
    return re.findall(r'"([^"]*)"', match.group(1))


def string_const(source, name):
    match = re.search(rf'\b{name}: &str = "([^"]*)";', source)
    assert match, f"stdlib.rs has no string constant {name}"
    return match.group(1)


def generated_template(source):
    """The text of the generated class in stdlib.rs, with the Rust format escapes undone."""
    match = re.search(r'let source = format!\(\s*r#"(.*?)"#\s*\);', source, re.S)
    assert match, "stdlib.rs has no generated class template"
    return match.group(1).replace("{{", "{").replace("}}", "}")


def javac_version():
    """The version `javac -version` prints, such as `25.0.5.1`."""
    out = subprocess.run(["javac", "-version"], capture_output=True, text=True, check=True).stdout
    for line in out.splitlines():
        if line.startswith("javac "):
            return line.removeprefix("javac ").rstrip()
    raise SystemExit(f"no version line in `javac -version` output: {out!r}")


def feature_of(version):
    """The leading number of a JDK version string: 25 for `25.0.5.1`, 28 for `28-ea`."""
    digits = re.match(r"\d+", version)
    assert digits, f"JDK version {version!r} starts with no release number"
    return int(digits.group())


def library_class_version(root):
    """The class version the library is built at: the newest the compiler reads,
    `MAX_CLASS_FILE_MAJOR`. Its release (the class version less 44) is the library's
    `--release`."""
    text = (root / CLASS_VERSION_RS).read_text()
    match = re.search(r"pub const MAX_CLASS_FILE_MAJOR: u16 = (\d+);", text)
    assert match, "class_version.rs has no MAX_CLASS_FILE_MAJOR"
    return int(match.group(1))


def generated_class(source, version, class_version):
    """What the library build writes as `java/lang/BuildJdk.java`: the javac's version, and the
    library's own release and class version."""
    runtime_version = version
    current = subprocess.run(["javac", "-version"], capture_output=True, text=True, check=True).stdout.strip()
    if current == f"javac {version}":
        java = subprocess.run(["java", "-XshowSettings:properties", "-version"],
                              capture_output=True, text=True)
        properties = dict(line.lstrip().split(" = ", 1) for line in java.stderr.splitlines()
                          if " = " in line)
        if java.returncode == 0 and properties.get("java.version") == version:
            runtime_version = properties.get("java.runtime.version", version)
    return (generated_template(source)
            .replace("{version}", version)
            .replace("{runtime_version}", runtime_version)
            .replace("{feature}", str(class_version - 44))
            .replace("{class_version}", str(class_version)))


def attr(text):
    return html.escape(text, quote=True)


def project_files(root, idea, generated, version):
    """Every file to write as {path: text}, in the order they are written."""
    source = (root / STDLIB_RS).read_text()
    roots = string_array(source, "SOURCE_ROOTS")
    flags = string_array(source, "JAVAC_FLAGS")
    class_path = string_const(source, "GENERATED_CLASS")
    name = root.name
    feature = feature_of(version)
    class_version = library_class_version(root)
    release = class_version - 44

    folders = [root / r for r in roots] + [generated]
    patch = ":".join(str(f) for f in folders)
    options = " ".join([*flags, "--release", str(release), "--patch-module", f"java.base={patch}"])

    def url(folder):
        if folder.is_relative_to(root):
            return f"file://$MODULE_DIR$/{folder.relative_to(root)}"
        return f"file://{folder}"

    def source_folder(folder):
        flag = ' generated="true"' if folder == generated else ""
        return f'      <sourceFolder url="{attr(url(folder))}" isTestSource="false"{flag} />'

    source_folders = "\n".join(source_folder(f) for f in folders)
    module = f"""<?xml version="1.0" encoding="UTF-8"?>
{XML_MARKER}
<module type="JAVA_MODULE" version="4">
  <component name="NewModuleRootManager" inherit-compiler-output="true">
    <exclude-output />
    <content url="file://$MODULE_DIR$">
{source_folders}
      <excludeFolder url="file://$MODULE_DIR$/target" />
    </content>
    <orderEntry type="sourceFolder" forTests="false" />
    <orderEntry type="inheritedJdk" />
  </component>
</module>
"""
    compiler = f"""<?xml version="1.0" encoding="UTF-8"?>
{XML_MARKER}
<project version="4">
  <component name="JavacSettings">
    <option name="ADDITIONAL_OPTIONS_OVERRIDE">
      <module name="{attr(name)}" options="{attr(options)}" />
    </option>
  </component>
</project>
"""
    modules = f"""<?xml version="1.0" encoding="UTF-8"?>
{XML_MARKER}
<project version="4">
  <component name="ProjectModuleManager">
    <modules>
      <module fileurl="file://$PROJECT_DIR$/.idea/{attr(name)}.iml" filepath="$PROJECT_DIR$/.idea/{attr(name)}.iml" />
    </modules>
  </component>
</project>
"""
    misc = f"""<?xml version="1.0" encoding="UTF-8"?>
{XML_MARKER}
<project version="4">
  <component name="ProjectRootManager" version="2" languageLevel="JDK_{release}" project-jdk-name="{feature}" project-jdk-type="JavaSDK" />
</project>
"""
    java = f"{JAVA_MARKER}\n{generated_class(source, version, class_version)}"
    return {
        idea / f"{name}.iml": module,
        idea / "compiler.xml": compiler,
        idea / "modules.xml": modules,
        idea / "misc.xml": misc,
        generated / class_path: java,
    }


def write_project(root, idea, generated, version, force):
    """Writes the project. Returns (written, left_alone, refused): the paths written, the paths
    left alone on purpose, and the existing files the script did not write. Nothing is written
    when any file is refused."""
    files = project_files(root, idea, generated, version)
    refused, left_alone, to_write = [], [], {}
    for path, text in files.items():
        if not path.exists():
            to_write[path] = text
        elif path.name == "misc.xml":
            left_alone.append(path)
        elif MARKER in path.read_text() or force:
            to_write[path] = text
        else:
            refused.append(path)
    if refused:
        return [], left_alone, refused
    for path, text in to_write.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
    return list(to_write), left_alone, []


def selftest():
    with tempfile.TemporaryDirectory() as scratch:
        scratch = pathlib.Path(scratch)
        root = scratch / "checkout"
        (root / STDLIB_RS).parent.mkdir(parents=True)
        (root / STDLIB_RS).write_text((REPO / STDLIB_RS).read_text())
        (root / CLASS_VERSION_RS).parent.mkdir(parents=True)
        (root / CLASS_VERSION_RS).write_text((REPO / CLASS_VERSION_RS).read_text())
        idea = root / ".idea"
        generated = root / GENERATED_DIR
        version = "25.0.5.1"

        written, left, refused = write_project(root, idea, generated, version, False)
        assert not left and not refused and len(written) == 5, (written, left, refused)
        for path in written:
            if path.suffix in (".xml", ".iml"):
                ET.parse(path)
        first = {p: p.read_text() for p in written}

        written, left, refused = write_project(root, idea, generated, version, False)
        assert len(written) == 4 and left == [idea / "misc.xml"] and not refused, "a rerun rewrites its own files"
        assert all(p.read_text() == first[p] for p in written), "a rerun changes a file"

        theirs = idea / "compiler.xml"
        theirs.write_text("<project/>\n")
        before = {p: p.read_text() for p in first}
        written, _, refused = write_project(root, idea, generated, "25.0.9", False)
        assert refused == [theirs] and not written, "a file without the marker must stop the run"
        assert theirs.read_text() == "<project/>\n"
        assert all(p.read_text() == before[p] for p in first), "a refused run wrote something"

        written, _, refused = write_project(root, idea, generated, "25.0.9", True)
        assert theirs in written and not refused, "--force replaces a file"
        build_jdk = (generated / "java/lang/BuildJdk.java").read_text()
        assert "25.0.9" in build_jdk
        assert '"69.0"' in build_jdk, "the class version is the library's, not the javac's"

        # A newer javac: the generated class and options still say the library's release.
        written, _, _ = write_project(root, idea, generated, "28-ea", True)
        build_jdk = (generated / "java/lang/BuildJdk.java").read_text()
        assert '"28-ea"' in build_jdk and '"25"' in build_jdk and '"69.0"' in build_jdk, build_jdk
        assert "--release 25 " in (idea / "compiler.xml").read_text()

        (idea / "misc.xml").write_text("<project/>\n")
        write_project(root, idea, generated, version, True)
        assert (idea / "misc.xml").read_text() == "<project/>\n", "misc.xml is never replaced"
    print("idea selftest: ok")


def main():
    if sys.argv[1:] == ["selftest"]:
        selftest()
        return 0
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--force", action="store_true", help="replace files this script did not write")
    parser.add_argument("--root", type=pathlib.Path, default=REPO, help="workspace root")
    parser.add_argument("--idea", type=pathlib.Path, help="project folder (default: ROOT/.idea)")
    parser.add_argument("--generated", type=pathlib.Path,
                        help=f"folder for the generated class (default: ROOT/{GENERATED_DIR})")
    args = parser.parse_args()
    root = args.root.resolve()
    idea = (args.idea or root / ".idea").resolve()
    generated = (args.generated or root / GENERATED_DIR).resolve()
    version = javac_version()
    written, left_alone, refused = write_project(root, idea, generated, version, args.force)
    if refused:
        print("not written, because these files exist and this script did not write them:", file=sys.stderr)
        for path in refused:
            print(f"  {path}", file=sys.stderr)
        print("Move them aside, or run `just idea --force` to replace them.", file=sys.stderr)
        return 1
    for path in written:
        print(f"wrote {path}")
    for path in left_alone:
        print(f"left {path} alone; the project SDK stays as it is")
    print(f"Open {root} in IntelliJ. The project SDK must be a JDK {library_class_version(root) - 44} or later.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
