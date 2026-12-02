package me.sshcrack.live_voice_translate.client;

//? if >=1.20.1 && <=1.21.1 {

import me.sshcrack.live_voice_translate.Languages;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Pick a target language: type to filter, click to choose. */
class LanguageScreen extends LayoutScreen {

    private final Consumer<String> onPick;
    private final List<Button> choices = new ArrayList<>();
    private EditBox search;
    private String query = "";
    private int pageIndex;
    private Button prev, next;
    private int listTop;

    LanguageScreen(Screen parent, Consumer<String> onPick) {
        super(Component.literal("Translate into..."), parent);
        this.onPick = onPick;
    }

    @Override
    protected void init() {
        super.init();
        search = new EditBox(font, left(), cursorY, columnWidth(), 20, Component.literal("Search"));
        search.setHint(Component.literal("Type to search, e.g. German or de").withStyle(ChatFormatting.DARK_GRAY));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            pageIndex = 0;
            rebuildChoices();
        });
        addRenderableWidget(search);
        setInitialFocus(search);
        cursorY += 26;
        listTop = cursorY;
        List<Button> bottom = bottomButtons(
            Component.literal("<"), (Button.OnPress) b -> { pageIndex--; rebuildChoices(); },
            Component.literal("Cancel"), (Button.OnPress) b -> onClose(),
            Component.literal(">"), (Button.OnPress) b -> { pageIndex++; rebuildChoices(); });
        prev = bottom.get(0);
        next = bottom.get(2);
        rebuildChoices();
    }

    private int perPage() {
        int rows = Math.max(1, (height - 32 - listTop) / 22);
        return rows * 2;
    }

    private void rebuildChoices() {
        for (Button b : choices) removeWidget(b);
        choices.clear();
        List<Languages.Language> matches = Languages.search(query);
        int per = perPage();
        int pages = Math.max(1, (matches.size() + per - 1) / per);
        pageIndex = Math.max(0, Math.min(pageIndex, pages - 1));
        int w = (columnWidth() - 4) / 2;
        for (int i = 0; i < per; i++) {
            int index = pageIndex * per + i;
            if (index >= matches.size()) break;
            Languages.Language language = matches.get(index);
            int x = left() + (i % 2) * (w + 4);
            int y = listTop + (i / 2) * 22;
            Button button = Button.builder(Component.literal(language.label()), b -> {
                onPick.accept(language.code);
                onClose();
            }).bounds(x, y, w, 20).build();
            choices.add(addRenderableWidget(button));
        }
        prev.active = pageIndex > 0;
        next.active = pageIndex < pages - 1;
    }
}
//?}
