package dev.laqta.edit;

/** Color filters. */
public enum Look {
    NONE(""),
    VIVID("eq=saturation=1.45:contrast=1.08"),
    WARM("colorbalance=rm=.12:gm=.03:bm=-.12"),
    COLD("colorbalance=rm=-.10:bm=.14"),
    CINEMA("eq=contrast=1.15:saturation=.85:gamma=.95,colorbalance=rs=-.06:bs=.10:rh=.08:bh=-.06"),
    TEAL("eq=contrast=1.08:saturation=1.2,colorbalance=rs=-.18:gs=.02:bs=.16:rh=.16:gh=.02:bh=-.16"),
    SUNSET("eq=saturation=1.25,colorbalance=rm=.18:gm=-.02:bm=-.10:rh=.12:bh=-.14"),
    GOLD("eq=saturation=1.1:contrast=1.05,colorbalance=rm=.14:gm=.08:bm=-.18"),
    PINK("eq=saturation=1.1:brightness=.02,colorbalance=rm=.14:gm=-.06:bm=.08"),
    PURPLE("colorbalance=rs=.08:gs=-.08:bs=.18:rm=.06:gm=-.10:bm=.14"),
    OCEAN("eq=saturation=1.2,colorbalance=rm=-.16:gm=.06:bm=.16"),
    FOREST("eq=saturation=1.15:contrast=1.05,colorbalance=rm=-.08:gm=.12:bm=-.08"),
    NETHER("eq=contrast=1.15:saturation=1.2,colorbalance=rs=.20:gs=-.06:bs=-.10:rm=.18:gm=-.08:bm=-.12"),
    MOON("eq=brightness=-.08:contrast=1.1:saturation=.6,colorbalance=rm=-.12:bm=.18"),
    BRIGHT("eq=brightness=.07:gamma=1.15:saturation=1.1"),
    DARK("eq=brightness=-.07:contrast=1.2:saturation=.9"),
    DRAMA("eq=contrast=1.4:saturation=.8"),
    FADED("eq=contrast=.82:saturation=.75:brightness=.05"),
    RETRO("eq=saturation=.7:contrast=.92:brightness=.04,colorbalance=rm=.10:bm=-.08"),
    SEPIA("colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131"),
    MONO("hue=s=0"),
    NOIR("hue=s=0,eq=contrast=1.5:brightness=-.05");

    final String filter;

    Look(String filter) { this.filter = filter; }
}
