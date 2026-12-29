package dev.laqta.edit;

import java.util.function.Consumer;

/** Ready looks for a text, each with its own font, colors and movement. */
public enum TextStyle {
    PLAIN(t -> { }),
    TITLE(t -> { t.size = 0.17f; t.y = 0.5f; t.shadow = true; t.enter = Anim.POP; t.leave = Anim.SHRINK; }),
    CAPTION(t -> { t.size = 0.075f; t.y = 0.86f; t.box = 0x000000; t.outlineWidth = 0; }),
    WORD_BY_WORD(t -> { t.size = 0.1f; t.y = 0.75f; t.color2 = 0x35F0C5; t.letters = Project.Text.Letters.KARAOKE; t.outlineWidth = 0.16f; t.enter = Anim.POP; }),
    TYPEWRITER(t -> { t.size = 0.08f; t.font = "Tajawal"; t.color = 0xB6FF9C; t.box = 0x0B120B; t.outlineWidth = 0; t.letters = Project.Text.Letters.TYPED; }),
    NEON_PINK(t -> { t.font = "Pacifico"; t.size = 0.15f; t.y = 0.5f; t.color = 0xFFE3F6; t.glow = 0xFF2BB5; t.outlineWidth = 0; t.enter = Anim.FADE; t.loop = Anim.Loop.PULSE; }),
    NEON_BLUE(t -> { t.font = "Bebas Neue"; t.size = 0.17f; t.y = 0.5f; t.color = 0xE2FBFF; t.glow = 0x18B8FF; t.outlineWidth = 0; t.enter = Anim.FADE; }),
    GOLD(t -> { t.font = "Rakkas"; t.size = 0.17f; t.y = 0.5f; t.color = 0xFFF3A6; t.color2 = 0xE08A00; t.outline = 0x4A2500; t.shadow = true; t.enter = Anim.ELASTIC; }),
    FIRE(t -> { t.font = "Lalezar"; t.size = 0.17f; t.y = 0.5f; t.color = 0xFFE14D; t.color2 = 0xFF3B1F; t.outline = 0x3A0500; t.glow = 0xFF6A00; t.enter = Anim.SHAKE; t.loop = Anim.Loop.TREMBLE; }),
    ICE(t -> { t.font = "Lalezar"; t.size = 0.16f; t.y = 0.5f; t.color = 0xFFFFFF; t.color2 = 0x4FC3FF; t.outline = 0x0B3A66; t.enter = Anim.RISE; }),
    COMIC(t -> { t.font = "Bangers"; t.size = 0.18f; t.y = 0.5f; t.color = 0xFFE800; t.outline = 0x111111; t.outlineWidth = 0.18f; t.angle = -6; t.shadow = true; t.enter = Anim.ELASTIC; }),
    PIXEL(t -> { t.font = "Press Start"; t.size = 0.085f; t.y = 0.5f; t.color = 0x7CFF6B; t.outline = 0x0D3B12; t.shadow = true; t.enter = Anim.BOUNCE; }),
    LAUGH(t -> { t.font = "Lalezar"; t.size = 0.15f; t.y = 0.3f; t.color = 0xFFFFFF; t.outline = 0xF97316; t.outlineWidth = 0.2f; t.loop = Anim.Loop.DANCE; t.enter = Anim.BOUNCE; }),
    CINEMA(t -> { t.font = "Aref Ruqaa"; t.size = 0.13f; t.y = 0.5f; t.color = 0xF2EAD8; t.outlineWidth = 0; t.shadow = true; t.enter = Anim.FADE; t.leave = Anim.FADE; t.enterTime = t.leaveTime = 1; }),
    LABEL(t -> { t.size = 0.075f; t.x = 0.24f; t.y = 0.82f; t.box = 0xEF2B2D; t.outlineWidth = 0; t.enter = Anim.FROM_LEFT; t.leave = Anim.FROM_LEFT; }),
    COUNTER(t -> { t.font = "Bebas Neue"; t.size = 0.12f; t.x = 0.86f; t.y = 0.13f; t.color = 0x111111; t.box = 0xFFD23F; t.outlineWidth = 0; t.enter = Anim.POP; });

    private final Consumer<Project.Text> change;

    TextStyle(Consumer<Project.Text> change) { this.change = change; }

    /** A new text in this look. */
    public Project.Text make(String value) {
        Project.Text text = new Project.Text();
        change.accept(text);
        text.value = value;
        return text;
    }

    /** Gives an existing text this look without moving it. */
    public void apply(Project.Text text) {
        Project.Text model = make(text.value);
        text.font = model.font;
        text.color = model.color;
        text.color2 = model.color2;
        text.outline = model.outline;
        text.outlineWidth = model.outlineWidth;
        text.glow = model.glow;
        text.shadow = model.shadow;
        text.box = model.box;
        text.letters = model.letters;
        text.enter = model.enter;
        text.leave = model.leave;
        text.loop = model.loop;
    }
}
