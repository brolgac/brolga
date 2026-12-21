interface Named {
    String name();

    default int nameLen() {
        return name().length();
    }

    static int helper(int x) {
        return x * 3;
    }
}

interface Scalable {
    int scale(int factor);
}

interface Drawable extends Named {
    int drawScore();
}

class Badge implements Drawable, Scalable {
    String label;
    int size;

    Badge(String label, int size) {
        this.label = label;
        this.size = size;
    }

    public String name() {
        return label;
    }

    public int drawScore() {
        return size * 2;
    }

    public int scale(int factor) {
        return size * factor;
    }
}

class Banner implements Scalable, Drawable {
    String title;
    int width;

    Banner(String title, int width) {
        this.title = title;
        this.width = width;
    }

    public String name() {
        return title;
    }

    public int nameLen() {
        return title.length() + 100;
    }

    public int drawScore() {
        return width + 7;
    }

    public int scale(int factor) {
        return width * factor + 1;
    }
}

class FancyBanner extends Banner {
    FancyBanner(String title, int width) {
        super(title, width);
    }

    public int drawScore() {
        return super.drawScore() * 10;
    }
}

public class InterfacesAndItables {
    static int measure(Drawable d, Scalable s) {
        return d.nameLen() + d.drawScore() + s.scale(4);
    }

    public static void main(String[] args) {
        Badge badge = new Badge("gold", 5);
        Banner banner = new Banner("hero", 8);
        FancyBanner fancy = new FancyBanner("vip", 3);

        Drawable[] drawables = new Drawable[3];
        drawables[0] = badge;
        drawables[1] = banner;
        drawables[2] = fancy;

        for (int i = 0; i < drawables.length; i++) {
            Drawable d = drawables[i];
            System.out.println(d.name());
            System.out.println(d.nameLen());
            System.out.println(d.drawScore());
        }

        // Direct invokevirtual on inherited interface default method
        System.out.println(badge.nameLen());
        System.out.println(measure(badge, badge));
        System.out.println(measure(fancy, fancy));
        System.out.println(Named.helper(14));
    }
}
