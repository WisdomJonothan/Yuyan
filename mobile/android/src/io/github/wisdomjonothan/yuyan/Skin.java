package io.github.wisdomjonothan.yuyan;

import android.content.SharedPreferences;
import android.content.res.Configuration;

/** Keycaps, text and actions are chosen together, also in the live picker. */
enum Skin {
    SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色"), CELADON("青瓷"), VIOLET("暮紫"),
    PEAKS("云岫"), ORBIT("星湾"), PALACE("丹阙","palace.jpg"), PIXEL("星轨"), BAMBOO("竹笺"),
    MIST("烟汀","mist.jpg");

    final String label,photo;
    Skin(String label){this(label,null);}
    Skin(String label,String photo){this.label=label;this.photo=photo;}
    boolean illustrated(){return this==PEAKS||this==ORBIT||photo!=null||this==PIXEL||this==BAMBOO;}

    static Skin read(SharedPreferences prefs){
        if(!prefs.contains("skin")){
            if(prefs.getBoolean("autoTheme",true))return SYSTEM;
            return prefs.getBoolean("dark",false)?DARK:LIGHT;
        }
        try{return valueOf(prefs.getString("skin","SYSTEM"));}
        catch(IllegalArgumentException e){return SYSTEM;}
    }
    void save(SharedPreferences prefs){prefs.edit().putString("skin",name()).apply();}

    static final class Colors {
        final int base,key,tool,ink,muted,selected,accent,action,onAction;
        Colors(int base,int key,int tool,int ink,int muted,int selected,int accent,int action,int onAction){
            this.base=base;this.key=key;this.tool=tool;this.ink=ink;this.muted=muted;
            this.selected=selected;this.accent=accent;this.action=action;this.onAction=onAction;
        }
    }
    Colors colors(Configuration config){
        if(this==SYSTEM)return ((config.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
                ?DARK:LIGHT).colors(config);
        switch(this){
            case PALACE:return new Colors(0xff30272a,0xe14d3b3d,0xf0352a2e,0xfffff7ed,0xffeee0d5,
                0xf14e4040,0xffe8cdb0,0xffd4b694,0xff302527);
            case MIST:return new Colors(0xff262729,0xe13d3f3e,0xf02d3031,0xfff1ece2,0xffd1cdc5,
                0xf1434442,0xffdfcfb7,0xffd9c6a7,0xff262729);
            case PIXEL:return new Colors(0xff0c1031,0xe5342b73,0xee171940,0xfff7f7ff,0xffc8d5ff,
                0xed302968,0xff7df7fa,0xff66f1ec,0xff101739);
            case BAMBOO:return new Colors(0xfff5ecd3,0xe7fffbea,0xefd4dfc4,0xff193f34,0xff44624f,
                0xf8f8e4c3,0xff7d2b1d,0xff245c46,0xfffffbe8);
            case PEAKS:return new Colors(0xfff9eedc,0xeafffdf5,0xe0c4dcd1,0xff153f3d,0xff385e55,
                0xe7fee7bc,0xff713c1c,0xff195b53,0xfffff9e9);
            case ORBIT:return new Colors(0xff141531,0xdc343659,0xea202442,0xfff9f7ff,0xffc7c7ec,
                0xe453487d,0xffffedc7,0xffc9c1ff,0xff1a1942);
            case DARK:return new Colors(0xff19212b,0xff343f4d,0xff273341,0xfff0f5f8,0xffb1c2cc,
                0xff254b4b,0xffa1ecda,0xff8fddcb,0xff082f33);
            case CELADON:return new Colors(0xffdfefe4,0xfffafff9,0xffbdd9c9,0xff173e37,0xff456658,
                0xffb8dfc7,0xff154e40,0xff256353,0xffffffff);
            case VIOLET:return new Colors(0xff241e34,0xff413751,0xff342b46,0xfffaf6ff,0xffcfc0e1,
                0xff56416e,0xfff0deff,0xffd6b7ff,0xff291542);
            default:return new Colors(0xffe4ebef,0xffffffff,0xffccd9e0,0xff182833,0xff506574,
                0xffc5eae1,0xff075950,0xff096e67,0xffffffff);
        }
    }
}
