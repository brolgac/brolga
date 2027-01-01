import java.nio.channels.spi.SelectorProvider;
import java.util.ServiceConfigurationError;

public class ChannelProvider {
    public static void main(String[] args) {
        if (System.getenv("CHANNEL_PROPERTY") != null) {
            System.setProperty("java.nio.channels.spi.SelectorProvider", "missing.Provider");
        }
        try {
            System.out.println(SelectorProvider.provider() == SelectorProvider.provider());
        } catch (ServiceConfigurationError rejected) {
            System.out.println(rejected.getClass().getName());
        }
    }
}
