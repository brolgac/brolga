# UnprovenAccess

This build cannot show that a class may access a member it uses. That happens in two cases:

- A member instruction disagrees with the kind of member it names, and this build cannot prove which linkage error the JVM would throw.
- A class uses a private member of another class, and the two are not in one nest. Either the member became private after its user was compiled, or the class they name as their host does not list them or is in another package. The JVM throws `IllegalAccessError`.

Recompile the caller and the defining class together.

The JVM checks access before some member-kind errors. The compiler needs the same result to preserve behavior.

For example, a changed member in `Nest$Open` can produce this finding when the supplied class also loses public access.
