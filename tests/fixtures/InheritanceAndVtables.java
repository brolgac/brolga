abstract class Shape {
    int id;

    Shape(int id) {
        this.id = id;
    }

    abstract int area();

    int weightedArea(int factor) {
        return area() * factor + id;
    }

    String kind() {
        return "shape";
    }
}

class Rect extends Shape {
    int w;
    int h;

    Rect(int id, int w, int h) {
        super(id);
        this.w = w;
        this.h = h;
    }

    int area() {
        return w * h;
    }

    String kind() {
        return "rect";
    }
}

class Square extends Rect {
    Square(int id, int side) {
        super(id, side, side);
    }

    int area() {
        // Exercises `invokespecial` super call.
        return super.area();
    }

    String kind() {
        return "square";
    }
}

class Tri extends Shape {
    int base;
    int height;

    Tri(int id, int base, int height) {
        super(id);
        this.base = base;
        this.height = height;
    }

    int area() {
        return (base * height) / 2;
    }

    String kind() {
        return "tri";
    }
}

public class InheritanceAndVtables {
    public static void main(String[] args) {
        Shape[] shapes = new Shape[4];
        shapes[0] = new Rect(1, 4, 5);
        shapes[1] = new Square(2, 6);
        shapes[2] = new Tri(3, 10, 7);
        // Exercises polymorphic ternary reference merge across block arguments.
        shapes[3] = (shapes.length > 2) ? new Square(4, 9) : new Tri(5, 2, 2);

        int total = 0;
        for (int i = 0; i < shapes.length; i++) {
            Shape s = shapes[i];
            System.out.println(s.kind());
            System.out.println(s.area());
            System.out.println(s.weightedArea(2));
            total += s.area();
        }
        System.out.println(total);
    }
}
