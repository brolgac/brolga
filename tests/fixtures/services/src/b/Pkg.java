package b;

class Pkg implements svc.Greeter {
    public Pkg() {
        System.out.println("new Pkg");
    }

    public String greet() {
        return "Pkg";
    }
}
