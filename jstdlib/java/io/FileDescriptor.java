package java.io;

/** A shared operating-system file descriptor. */
public final class FileDescriptor {
    public static final FileDescriptor in = new FileDescriptor(0);
    public static final FileDescriptor out = new FileDescriptor(1);
    public static final FileDescriptor err = new FileDescriptor(2);

    private int number;

    public FileDescriptor() {
        this(-1);
    }

    FileDescriptor(int number) {
        this.number = number;
    }

    int number() {
        return number;
    }

    int take() {
        int value = number;
        number = -1;
        return value;
    }

    public boolean valid() {
        return number >= 0;
    }
}
