// `Stale` and `StaleImpl` are not compiled again, so their supertypes are of the wrong kind
// for the later versions. Nothing uses them.

class Base {}

class Stale extends Base {
    static {
        System.out.println("never");
    }
}

interface Face {}

class StaleImpl implements Face {}

// Stale classes named like the descriptors of the primitive types, which name no class.
class B extends Base {}

class C extends Base {}

class D extends Base {}

class F extends Base {}

class I extends Base {}

class J extends Base {}

class S extends Base {}

class Z extends Base {}
