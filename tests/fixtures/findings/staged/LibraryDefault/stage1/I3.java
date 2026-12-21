// Becomes abstract in stage2, as when a library supertype's default is not carried here.
interface I3 {
    default java.util.stream.DoubleStream futureDefault(double left, double right) {
        return null;
    }
}
