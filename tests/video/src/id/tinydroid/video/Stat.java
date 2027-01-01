package id.tinydroid.video;
import java.util.*;
/** What was seen and heard of the clips. Of the main thread alone, but for what is marked. */
final class Stat {
    /** Pictures that were seen, that their player left out, that came to the texture and were gone before anybody saw them; clips that were opened, that ran */
    int seen, left, gone, opened, ran, wrong, looks, errors;
    /** Sound that was not there in time */
    int gaps;
    double secs, due;
    final List<Float> late = new ArrayList<>(), apart = new ArrayList<>(), first = new ArrayList<>();
    static float at(List<Float> l, double p) { if (l.isEmpty()) return 0; Collections.sort(l); return l.get(Math.min(l.size() - 1, (int) (l.size() * p))); }
    void add(Stat o) { seen += o.seen; left += o.left; gone += o.gone; opened += o.opened; ran += o.ran; wrong += o.wrong; looks += o.looks; errors += o.errors; gaps += o.gaps; secs += o.secs; due += o.due; late.addAll(o.late); apart.addAll(o.apart); first.addAll(o.first); }
    @Override public String toString() {
        return String.format(Locale.US, "%d clips, %d ran %.0f s; pictures: %.0f due, %d seen, %d left out, %d covered; late: half %.1f ms, 95%% %.1f, worst %.1f; sound: %d gaps, from the picture: half %.0f ms, worst %.0f; to the first picture: half %.0f ms, worst %.0f; looked at %d, %d wrong; %d errors",
            opened, ran, secs, due, seen, left, gone, at(late, .5), at(late, .95), at(late, 1), gaps, at(apart, .5), at(apart, 1), at(first, .5), at(first, 1), looks, wrong, errors);
    }
}
