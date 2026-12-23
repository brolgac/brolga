public class SuperOfObject {
    public static void main(String[] args) throws CloneNotSupportedException {
        System.out.println("one " + new UnderOne().calls());
        System.out.println("two " + new UnderLower().calls());
        System.out.println("library " + new UnderFailure().calls());
        System.out.println("interface " + new UnderBare().calls());
        System.out.println("lost " + new UnderGone().calls());
        System.out.println("lost two " + new UnderGoneLower().calls());
        Forms forms = new Forms();
        System.out.println(forms.lambdas());
        System.out.println(forms.inner());
        System.out.println(forms.cloning());
        System.out.println(new Uncloneable().cloning());
        SuperOfAbstract.run(args);
    }
}
