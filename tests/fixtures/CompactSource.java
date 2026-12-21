// A compact source file: no class declaration, java.base imported, an instance main.

int calls = 0;

record Entry(String word, int length) {}

String greet(String who) {
    calls++;
    return "hello, " + who;
}

void main() {
    var name = IO.readln("name? ");
    IO.println(greet(name));
    IO.println();
    var words = new ArrayList<Entry>();
    for (String line = IO.readln(); line != null; line = IO.readln()) {
        words.add(new Entry(line, line.length()));
    }
    words.sort(Comparator.comparingInt(Entry::length).thenComparing(Entry::word));
    words.forEach(IO::println);
    IO.print("calls: ");
    IO.println(calls);
    IO.println(Stream.of("a", "b").map(String::toUpperCase).collect(Collectors.joining(",")));
    IO.println(readAgain());
}

String readAgain() {
    return IO.readln() + " " + IO.readln(null) + " " + IO.readln("");
}
