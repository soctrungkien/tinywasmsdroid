package id.tinydroid.video;
import android.graphics.*;
import android.view.Choreographer;
import java.util.*;
/** What a big app keeps in its Java heap besides what is seen: posts with their words, numbers and lists, which lie in the heap in the order in which they came.
 *  With each picture a few of them are needed: nearly always out of a small part that moves on slowly and is spread over all pages, sometimes any of the first
 *  half, never of the second. And some are replaced, so that there is something to collect. */
final class Load implements Choreographer.FrameCallback {
    static final class Post { String who, words; long[] numbers; ArrayList<Object> tags = new ArrayList<>(); HashMap<String, Object> more = new HashMap<>(); Post next; int seen; }
    final Post[] all; final Random r = new Random(1); int turn; long sum;
    Load(int mb) {
        Runtime t = Runtime.getRuntime(); ArrayList<Post> l = new ArrayList<>(); long was = t.totalMemory() - t.freeMemory();
        do { for (int i = 0; i < 500; i++) l.add(make(l.size())); } while (t.totalMemory() - t.freeMemory() - was < (long) mb << 20 && l.size() < mb * 2000);
        all = l.toArray(new Post[0]); for (int i = 0; i < all.length; i++) all[i].next = all[r.nextInt(all.length)];
        Video.say("load: " + all.length + " posts, " + (t.totalMemory() - t.freeMemory() - was >> 20) + " MB");
        Choreographer.getInstance().postFrameCallback(this);
    }
    Post make(int i) {
        Post p = new Post(); p.who = "user_" + r.nextInt(100000); StringBuilder s = new StringBuilder(); for (int k = 10 + r.nextInt(30); k > 0; k--) s.append(Integer.toString(r.nextInt(1 << 20), 36)).append(' ');
        p.words = s.toString(); p.numbers = new long[8 + r.nextInt(24)]; for (int k = 0; k < p.numbers.length; k += 2) p.numbers[k] = r.nextInt(50000);
        for (int k = 0; k < 4; k++) { p.tags.add("#" + r.nextInt(5000)); p.more.put("k" + k, r.nextInt(3000)); }
        return p;
    }
    @Override public void doFrame(long ns) {
        turn++; int n = all.length / 2, hot = Math.max(1, n / 24);
        for (int k = 0; k < 60; k++) {
            // (a prime number spreads neighbours over the heap)
            int i = k % 15 == 14 ? r.nextInt(n) : (int) ((turn / 20 + (long) r.nextInt(hot)) % n * 7919 % n);
            Post p = all[i]; p.seen++; sum += p.words.length() + p.numbers[0] + p.tags.size() + p.more.size() + ((String) p.tags.get(1)).length();
        }
        for (int k = 0; k < 3; k++) { int i = r.nextInt(n); Post p = make(i); p.next = all[i].next; all[i] = p; }
        Choreographer.getInstance().postFrameCallback(this);
    }
    /** As phones take them from the net; nobody recycles it */
    static Bitmap photo(int i) {
        int w = 720, h = 900; Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); Paint p = new Paint(1);
        p.setShader(new LinearGradient(0, 0, w, h, 0xff000000 | i * 0x3f5a77, 0xff000000 | (i + 3) * 0x71c2e1, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h, p); p.setShader(null);
        Random r = new Random(i); for (int k = 0; k < 60; k++) { p.setColor(r.nextInt() | 0xff000000); c.drawCircle(r.nextInt(w), r.nextInt(h), 10 + r.nextInt(60), p); }
        return b;
    }
}
