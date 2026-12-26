//! The library methods that compile a regular expression from an argument. The lifter sends a
//! call whose expression is a constant to a variant that keeps the compiled pattern.

const STRING: &str = "java/lang/String";
const PATTERN: &str = "java/util/regex/Pattern";

/// What a variant calls in place of `Pattern.compile(String)`, with the same descriptor.
const KEPT: &str = "__jrtKept";

/// Owner, name, descriptor, the variant's name, and where the expression is among the call's
/// operands, the receiver included.
const CALLS: [(&str, &str, &str, &str, usize); 7] = [
    (
        STRING,
        "matches",
        "(Ljava/lang/String;)Z",
        "__jrtMatches",
        1,
    ),
    (
        STRING,
        "split",
        "(Ljava/lang/String;)[Ljava/lang/String;",
        "__jrtSplit",
        1,
    ),
    (
        STRING,
        "split",
        "(Ljava/lang/String;I)[Ljava/lang/String;",
        "__jrtSplit",
        1,
    ),
    (
        STRING,
        "splitWithDelimiters",
        "(Ljava/lang/String;I)[Ljava/lang/String;",
        "__jrtSplitWithDelimiters",
        1,
    ),
    (
        STRING,
        "replaceAll",
        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
        "__jrtReplaceAll",
        1,
    ),
    (
        STRING,
        "replaceFirst",
        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
        "__jrtReplaceFirst",
        1,
    ),
    (
        PATTERN,
        "matches",
        "(Ljava/lang/String;Ljava/lang/CharSequence;)Z",
        "__jrtMatches",
        0,
    ),
];

/// The name the program wrote for a call, or `compile` for the helper that stands for it.
pub(crate) fn written_name<'a>(owner: &str, name: &'a str) -> &'a str {
    if is_helper(owner, name) {
        return "compile";
    }
    CALLS
        .iter()
        .find(|(o, _, _, variant, _)| (*o, *variant) == (owner, name))
        .map_or(name, |&(_, written, ..)| written)
}

pub(crate) fn is_helper(owner: &str, name: &str) -> bool {
    (owner, name) == (PATTERN, KEPT)
}

/// The variant of a call that takes a regular expression, with the same descriptor, and the
/// index of the expression among the operands.
pub fn kept_variant(owner: &str, name: &str, descriptor: &str) -> Option<(&'static str, usize)> {
    CALLS
        .iter()
        .find(|(o, n, d, _, _)| (*o, *n, *d) == (owner, name, descriptor))
        .map(|&(_, _, _, variant, operand)| (variant, operand))
}
