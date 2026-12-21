class Node {
    int value;
    Node next;

    Node(int value, Node next) {
        this.value = value;
        this.next = next;
    }

    int sum() {
        int acc = 0;
        Node cur = this;
        while (cur != null) {
            acc += cur.value;
            cur = cur.next;
        }
        return acc;
    }
}

class FieldPack {
    boolean flag;
    byte b;
    char c;
    short s;
    int i;
    long l;
    double d;
    String label;

    FieldPack(boolean flag, byte b, char c, short s, int i, long l, double d, String label) {
        this.flag = flag;
        this.b = b;
        this.c = c;
        this.s = s;
        this.i = i;
        this.l = l;
        this.d = d;
        this.label = label;
    }
}

public class ObjectsAndFields {
    static Node reverse(Node head) {
        Node prev = null;
        Node cur = head;
        while (cur != null) {
            Node nxt = cur.next;
            cur.next = prev;
            prev = cur;
            cur = nxt;
        }
        return prev;
    }

    public static void main(String[] args) {
        Node list = null;
        for (int i = 1; i <= 10; i++) {
            list = new Node(i * i, list);
        }
        System.out.println(list.sum());
        Node rev = reverse(list);
        System.out.println(rev.value);
        System.out.println(rev.sum());
        System.out.println(rev == rev);
        System.out.println(rev == rev.next);
        System.out.println(rev.equals(rev));
        System.out.println(rev.equals(rev.next));

        FieldPack fp = new FieldPack(true, (byte) -42, 'Z', (short) -1024, 123456, 9876543210L, 3.25, "packed");
        System.out.println(fp.flag);
        System.out.println((int) fp.b);
        System.out.println(fp.c);
        System.out.println((int) fp.s);
        System.out.println(fp.i);
        System.out.println(fp.l);
        System.out.println(fp.d);
        System.out.println(fp.label);
    }
}
