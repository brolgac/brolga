package demo;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;
import jakarta.inject.Named;

@Factory
public class Settings {
    @Bean
    @Named("who")
    String who() {
        return "crane";
    }
}
