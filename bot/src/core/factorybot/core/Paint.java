package factorybot.core;

/** What the menu needs to draw itself. The game draws it on the screen, the tests into a picture. */
public interface Paint {
    void rect(int x, int y, int w, int h, int argb);
    void text(String s, int x, int y, int argb);
    int width(String s);
    /** The picture of an item, size 16 times big. */
    void item(String id, int x, int y, float big);
    /** A picture of my own, drawn into that box. Same key, same picture. */
    void image(String key, int[] argb, int w, int h, int x, int y, int dw, int dh);
    void clip(int x, int y, int w, int h);
    void unclip();
}
