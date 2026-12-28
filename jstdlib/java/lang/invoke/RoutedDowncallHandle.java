package java.lang.invoke;

import brolga.internal.foreign.CallFrame;
import brolga.internal.foreign.Router;
import java.lang.foreign.MemorySegment;

/** A call whose descriptor is marshalled through a frame. */
final class RoutedDowncallHandle extends DowncallHandle {
    private final String key;
    private final Router router;

    RoutedDowncallHandle(MethodType type, Router router) {
        super(type);
        this.key = type.descriptorString();
        this.router = router;
    }

    @Override
    public CallFrame frame(String key, String found) {
        if (this.key != key) {
            throw wrongType(this, found);
        }
        return router.frame();
    }

    @Override
    protected MethodHandle __jrtBound(Object x) {
        if (type().parameterCount() == 0 || type().parameterType(0) != MemorySegment.class) {
            throw unbindable();
        }
        return new RoutedDowncallHandle(type().dropParameterTypes(0, 1), router.bind((MemorySegment) x));
    }
}
