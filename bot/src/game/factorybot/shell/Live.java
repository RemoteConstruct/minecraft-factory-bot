package factorybot.shell;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;

/** The bot as the shell sees it: everything behind this can be changed while the game runs. */
public interface Live {
    void command(String line);
    CompletableFuture<Suggestions> suggest(SuggestionsBuilder b);
    /** Save, let go of everything and take every listener down. */
    void close();
}
