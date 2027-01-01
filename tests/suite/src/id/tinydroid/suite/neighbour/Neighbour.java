package id.tinydroid.suite.neighbour;

import id.tinydroid.suite.Tables;

/** In another package than what it extends: it does not override what only that package sees. */
public class Neighbour extends Tables.Base {
    public int own() { return 2; }
    protected int shared() { return 20; }
}
