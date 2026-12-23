public class UnderMeasured extends Measured {
    public String measured() {
        return super.measure(SuperOfAbstract.first(), SuperOfAbstract.second()) + " after";
    }

    public String handled() {
        try {
            return super.measure(3, 4) + " after";
        } catch (AbstractMethodError e) {
            return "caught " + e.getMessage();
        } finally {
            System.out.println("finally");
        }
    }
}
