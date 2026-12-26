# GenericSignatures

This library cannot read the generic signature of a class: `Class.getGenericSuperclass`, `getGenericInterfaces` and `getTypeParameters`, and `GenericDeclaration.getTypeParameters`, do not exist.

Where the generic type is known when the code is written, say it in the code: implement `ParameterizedType` and the other type interfaces yourself, or have an annotation processor generate those objects. An anonymous subclass of a type token, which reads its own generic superclass, does not work here. Keep a `ParameterizedType` used as a map key to the `equals` and `hashCode` the JDK documents.

```java
static void exampleGenericSignatures() throws Exception {
    Type element = String.class;
    ParameterizedType names = new ParameterizedType() {
        public Type[] getActualTypeArguments() { return new Type[] {element}; }
        public Type getRawType() { return List.class; }
        public Type getOwnerType() { return null; }
    };
    System.out.println(names.getRawType().getTypeName() + " of " + names.getActualTypeArguments()[0].getTypeName());
}
```
