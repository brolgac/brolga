import java.util.Scanner;

// Whether what hasNextInt accepted outlasts a findAll stream that reads far past it.
public class ScannerKeptAnswer {
    public static void main(String[] args) {
        Scanner s = new Scanner("7 " + "a".repeat(2000) + "Z 8");
        s.hasNextInt();
        s.findAll("Z").findFirst();
        System.out.println(s.nextInt());
    }
}
