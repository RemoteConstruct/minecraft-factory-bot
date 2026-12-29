package factorybot.core;

import com.google.gson.JsonObject;
import java.util.List;

/** Messages between the bot and Claude. Calls come from the client thread and must return at once. */
public interface Link {
    void state(JsonObject state);
    void event(JsonObject e);
    void result(JsonObject r);
    void chests(JsonObject c);
    void question(JsonObject q);
    /** One line for people. */
    default void diary(String line) {}
    /** Lines of the job log, for whoever looks at the run later. */
    default void jobs(String lines) {}
    /** Where larger things may be put down, or null. */
    default java.nio.file.Path folder() { return null; }
    /** Raw order lines that arrived since the last call. */
    List<String> orders();
    /** Raw contents of answer.json when it changed, or null. */
    String answer();
    /** For tests and for running without a link folder. */
    Link NONE = new Link() {
        public void state(JsonObject s) {} public void event(JsonObject e) {} public void result(JsonObject r) {}
        public void chests(JsonObject c) {} public void question(JsonObject q) {}
        public List<String> orders() { return List.of(); } public String answer() { return null; }
    };
}
