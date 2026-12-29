package com.mkf.foldspace;

import java.util.Arrays;
import static com.mkf.foldspace.WorkspacePolicy.*;

public final class WorkspacePolicyTest {
    private static int checks;
    private static void check(boolean ok){checks++;if(!ok)throw new AssertionError("Workspace policy check "+checks);}
    public static void main(String[] args){
        check(WorkspacePolicy.category("com.ss.android.ugc.aweme","抖音",false,false).equals("视频"));
        check(WorkspacePolicy.category("tv.danmaku.bili","哔哩哔哩",false,false).equals("视频"));
        check(WorkspacePolicy.category("tv.danmaku.bili","B站",false,false).equals(VIDEO));
        check(WorkspacePolicy.category("com.tencent.qqlive","WeTV",false,false).equals(VIDEO));
        check(WorkspacePolicy.category("org.videolan.vlc","VLC",false,false).equals(VIDEO));
        check(WorkspaceNative.nextVideo(new int[]{GAME_KIND,VIDEO_KIND,GAME_KIND},1,1)==-1);
        check(WorkspaceNative.nextVideo(new int[]{GAME_KIND,VIDEO_KIND,VIDEO_KIND},Integer.MIN_VALUE,-1)==2);
        check(WorkspacePolicy.category("com.tencent.tmgp.sgame","王者荣耀",false,false).equals("游戏"));
        check(WorkspacePolicy.category("com.mihoyo.GenshinImpact","原神",false,false).equals("游戏"));
        check(WorkspacePolicy.category("unknown.game","New Game",false,true).equals("游戏"));
        check(WorkspacePolicy.category("unknown.video","New Video",true,false).equals("视频"));
        check(WorkspacePolicy.category("game.video","视频游戏",true,true).equals("游戏"));
        check(WorkspacePolicy.category("com.android.settings","设置",false,false).equals("其他"));
        check(WorkspacePolicy.category("com.tencent.mm","微信",false,false).equals("其他"));
        check(WorkspacePolicy.category("com.netease.cloudmusic","网易云音乐",false,false).equals("其他"));
        check(WorkspacePolicy.slot("视频")==0);check(WorkspacePolicy.slot("游戏")==1);check(WorkspacePolicy.slot("其他")==0);
        check(WorkspacePolicy.category("example.game","🀄 明日方舟",false,false).equals(GAME));
        check(WorkspacePolicy.category("unknown","🎥 抖音",false,false).equals(VIDEO));

        int[] kinds={GAME_KIND,VIDEO_KIND,VIDEO_KIND,GAME_KIND,OTHER_KIND};
        String[] names={"game","com.ss.android.ugc.aweme","bilibili.tv","game.two","other"};
        long[] recent={1700000000000L,0,0,0,1800000000000L};
        check(Arrays.equals(WorkspaceNative.directory(kinds,VIDEO_KIND),new int[]{1,2}));
        check(Arrays.equals(WorkspaceNative.ranked(names,kinds,recent,ALL,""),new int[]{0,1,2,3}));
        check(Arrays.equals(WorkspaceNative.ranked(names,kinds,recent,VIDEO_KIND,"bilibili.tv"),new int[]{2}));
        check(WorkspaceNative.ranked(new String[0],new int[0],new long[0],ALL,"").length==0);
        check(WorkspaceNative.nextVideo(kinds,2,1)==1);
        check(WorkspaceNative.nextVideo(kinds,-1,-1)==2);
        check(WorkspaceNative.nextVideo(new int[]{VIDEO_KIND},0,1)==-1);
        try{
            WorkspaceNative.ranked(names,kinds,new long[0],ALL,"");
            throw new AssertionError("Mismatched array lengths were accepted");
        }catch(IllegalArgumentException expected){checks++;}

        Plan automatic=new Plan(AUTOMATIC,true,VIDEO_KIND,true,true,true,true);
        check(!automatic.paired && automatic.upper==OPEN_SELECTED && automatic.lower==CLOSE);
        Plan pick=new Plan(PICK,false,GAME_KIND,true,false,true,true);
        check(!pick.paired && pick.upper==CLOSE && pick.lower==OPEN_SELECTED);
        Plan pair=new Plan(START_PAIR,false,OTHER_KIND,true,false,true,true);
        check(pair.paired && pair.upper==REUSE && pair.lower==OPEN_PREFERRED && pair.screen==RUNTIME);
        Plan missing=new Plan(START_PAIR,false,OTHER_KIND,false,false,false,true);
        check(missing.paired && missing.upper==KEEP && missing.lower==OPEN_PREFERRED && missing.screen==VIDEO_DIRECTORY);
        Plan chooser=new Plan(CHOOSE_GAME,false,OTHER_KIND,true,false,true,true);
        check(chooser.paired && chooser.upper==KEEP && chooser.lower==KEEP && chooser.screen==GAME_DIRECTORY);
        Plan single=new Plan(SINGLE_VIDEO,true,OTHER_KIND,true,true,true,true);
        check(!single.paired && single.upper==KEEP && single.lower==CLOSE);
        check(WorkspaceNative.runtime(true,true)==TOOLBAR);
        check(WorkspaceNative.runtime(false,true)==TOOLBAR);
        check(WorkspaceNative.runtime(true,false)==PAD);
        check(WorkspaceNative.runtime(false,false)==CATALOG);
        int[] layout=WorkspaceNative.layout(810,1001,2,20,8,true,false);
        check(layout.length==16 && layout[2]==810 && layout[3]==500 && layout[9]==500 && layout[11]==501);
        check(layout[12]+layout[14]==810 && layout[15]==176);
        check(WorkspaceNative.pages(9)==3 && WorkspaceNative.pages(0)==1);
        check(WorkspaceNative.visiblePage(1200,800,3)==2);
        check(WorkspaceNative.heroPage(1,5,5000,0,24,true)==2);
        check(WorkspaceNative.gridPage(1,20,800,800,-200,true)==0);
        check(WorkspaceNative.gridPage(1,20,800,800,-200,false)==1);

        // Exercise per-entry JNI local reference cleanup in a large catalog.
        String[] many=new String[1024];
        Arrays.fill(many,"com.example.app");
        check(Arrays.equals(WorkspaceNative.ranked(many,new int[1024],new long[1024],ALL,""),new int[]{0,1,2,3}));
        System.out.println("PASS: "+checks+" workspace JNI, catalog, pairing, layout and paging assertions");
    }
}
