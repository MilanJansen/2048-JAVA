package game;

public enum Direction {
    UP, RIGHT, DOWN, LEFT;
    public static Direction at(int action) { return values()[action]; }
}
