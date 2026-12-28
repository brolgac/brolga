/**
 * Conditions whose side writes a local and reads it again. The inner condition leaves the write and
 * the read in different blocks, so the read is still there when the outer one is turned into moves.
 */
public class IfSelectReads {
    static int raised(int n) {
        int result = 0;
        if (n > 3) {
            int c = n;
            if (c < 9) {
                c = 9;
            }
            result = c;
        }
        return result;
    }

    static int constant(int n) {
        int result = 0;
        if (n > 3) {
            int c = -8;
            if (c < -5) {
                c = -5;
            }
            result = c;
        }
        return result;
    }

    static int unused(int n) {
        if (n > 3) {
            int c = -8;
            if (c < -5) {
                c = -5;
            }
            int last = c;
        }
        return n;
    }

    static int otherSide(int n) {
        int result;
        if (n > 3) {
            result = n;
        } else {
            int c = n;
            if (c < 0) {
                c = 0;
            }
            result = c;
        }
        return result;
    }

    static int bothSides(int n, int m) {
        int result;
        if (n > m) {
            int c = n;
            if (c > 5) {
                c = 5;
            }
            result = c;
        } else {
            int c = m;
            if (c < 2) {
                c = 2;
            }
            result = c;
        }
        return result;
    }

    static int writtenTwice(int n, int m) {
        int c = n;
        int result = m;
        if (n > m) {
            c = m;
            if (c < 4) {
                c = 4;
            }
            result = c;
            c = n;
        }
        return result * 100 + c;
    }

    static int swapped(int low, int high) {
        if (low > high) {
            int kept = low;
            if (kept < 0) {
                kept = 0;
            }
            low = high;
            high = kept;
        }
        return low * 100 + high;
    }

    static long longs(long n) {
        long result = 1;
        if (n > 3) {
            long c = n;
            if (c < 9) {
                c = 9;
            }
            result = c;
        }
        return result;
    }

    record Limited(int value) {
        Limited {
            if (value < -5) {
                value = -5;
            }
        }
    }

    static int inConstructor(int n) {
        int result = 7;
        if (n > 3) {
            result = new Limited(-n).value();
        }
        return result;
    }

    static int inLoop(int rounds) {
        int sum = 0;
        for (int i = 0; i < rounds; i++) {
            int step = 1;
            if ((i & 1) == 0) {
                int c = i;
                if (c > 6) {
                    c = 6;
                }
                step = c;
            }
            sum = sum * 3 + step;
        }
        return sum;
    }

    public static void main(String[] args) {
        for (int n = -2; n < 12; n++) {
            System.out.println(n + ": " + raised(n) + " " + constant(n) + " " + unused(n) + " "
                    + otherSide(n) + " " + longs(n) + " " + inConstructor(n) + " " + inLoop(n));
            for (int m = -1; m < 8; m += 3) {
                System.out.println("  " + m + ": " + bothSides(n, m) + " " + writtenTwice(n, m) + " "
                        + swapped(n, m));
            }
        }
    }
}
