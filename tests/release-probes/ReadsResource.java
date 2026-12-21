public class ReadsResource {
    public static void main(String[] args) {
        System.out.println(ReadsResource.class.getResourceAsStream("/secret.txt") != null);
    }
}
