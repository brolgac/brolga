import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.Vector;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * The library's locking classes in a program that starts no task: lock queues, condition waits
 * and synchronized library methods all stay in their one-thread form, so it links none of the
 * scheduler.
 */
public class LibraryLocksWithoutTasks {
    public static void main(String[] args) {
        ReentrantLock lock = new ReentrantLock(true);
        lock.lock();
        lock.lock();
        Condition condition = lock.newCondition();
        condition.signalAll();
        System.out.println("lock " + lock.getHoldCount() + " " + lock.hasQueuedThreads() + " "
                + lock.getWaitQueueLength(condition) + " " + lock.tryLock());
        lock.unlock();
        lock.unlock();
        lock.unlock();

        ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        rw.writeLock().lock();
        rw.readLock().lock();
        rw.writeLock().unlock();
        System.out.println("read-write " + rw.getReadHoldCount() + " " + rw.writeLock().tryLock()
                + " " + rw.getQueueLength());
        rw.readLock().unlock();

        StringBuffer buffer = new StringBuffer("ab");
        buffer.append(1).insert(0, 'x').repeat("yz", 2);
        Vector<String> vector = new Vector<>();
        vector.add("v");
        vector.addAll(vector.subList(0, 1));
        Hashtable<String, Integer> table = new Hashtable<>();
        table.merge("k", 1, Integer::sum);
        table.computeIfAbsent("j", k -> 2);
        Properties properties = new Properties();
        properties.setProperty("p", "q");
        Map<String, String> sorted = Collections.synchronizedNavigableMap(new TreeMap<>(Map.of("a", "b")));
        Map<String, String> plain = Collections.synchronizedMap(new HashMap<>());
        plain.put("c", "d");
        System.out.println(buffer + " " + vector + " " + new TreeMap<>(table) + " "
                + properties.getProperty("p") + " " + sorted + " " + plain);

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
        out.println("printed");
        out.printf("%d%n", 7);
        StringWriter text = new StringWriter();
        PrintWriter writer = new PrintWriter(text);
        writer.println("written");
        writer.flush();
        System.out.print(bytes.toString(StandardCharsets.UTF_8) + text);
    }
}
