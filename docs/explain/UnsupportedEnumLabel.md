# UnsupportedEnumLabel

A qualified enum label in a pattern switch names a class without the enum shape this build needs.

Recompile the enum and switch together from Java source.

The class or its constants may have changed after the switch was compiled. The finding identifies the part that does not agree.

For example, a switch over `Shape.A` produces this finding when the supplied `Shape.A` field is no longer an enum constant.
