import module java.base;

/** A module import declaration (JEP 511), using names from several packages of `java.base`. */
public class ModuleImports {
    public static void main(String[] args) {
        List<Integer> numbers = new ArrayList<>(List.of(3, 1, 2));
        Collections.sort(numbers);
        System.out.println(numbers.stream().map(String::valueOf).collect(Collectors.joining(",")));
        Function<Integer, Integer> twice = n -> n * 2;
        System.out.println(twice.apply(21));
        System.out.println(new AtomicInteger(5).incrementAndGet());
        System.out.println(Duration.ofMinutes(90));
        System.out.println(new BigDecimal("1.50").add(BigDecimal.ONE));
        System.out.println(new String("bytes".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }
}
