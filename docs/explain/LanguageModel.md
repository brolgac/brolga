# LanguageModel

This library lacks `javax.lang.model.SourceVersion` and `element.Modifier`.

Run annotation processing or source-model inspection with `javac` before the native build. `Character.isJavaIdentifierStart` and `isJavaIdentifierPart` can check code points, but they do not reject keywords or replace `SourceVersion`'s rules.
