package com.mkf.foldspace;

/** Typed Java view of the Rust workspace protocol. Also used by desktop JNI tests. */
final class WorkspacePolicy {
    static final String VIDEO = "视频", GAME = "游戏", OTHER = "其他";
    static final int VIDEO_KIND = 0, GAME_KIND = 1, OTHER_KIND = 2, ALL = -1;
    static final int PICK = 0, AUTOMATIC = 1, START_PAIR = 2, CHOOSE_GAME = 3, SINGLE_VIDEO = 4;
    static final int KEEP = 0, CLOSE = 1, OPEN_SELECTED = 2, OPEN_PREFERRED = 3, REUSE = 4;
    static final int RUNTIME = 0, VIDEO_DIRECTORY = 1, GAME_DIRECTORY = 2;
    static final int CATALOG = 0, PAD = 1, TOOLBAR = 2;
    private WorkspacePolicy() {}

    static int kind(String category) {
        return VIDEO.equals(category) ? VIDEO_KIND : GAME.equals(category) ? GAME_KIND : OTHER_KIND;
    }

    static String category(String pkg, String label, boolean video, boolean game) {
        switch (WorkspaceNative.classify(pkg, label, video, game)) {
            case VIDEO_KIND: return VIDEO;
            case GAME_KIND: return GAME;
            default: return OTHER;
        }
    }

    static int slot(String category) { return WorkspaceNative.slot(kind(category)); }

    static final class Plan {
        final boolean paired;
        final int upper, lower, screen;
        Plan(int event, boolean pairMode, int category, boolean activeVideo, boolean activeGame,
             boolean availableVideo, boolean availableGame) {
            int[] plan = WorkspaceNative.plan(event, pairMode, category, activeVideo, activeGame,
                    availableVideo, availableGame);
            paired = plan[0] != 0;
            upper = plan[1];
            lower = plan[2];
            screen = plan[3];
        }
    }
}
