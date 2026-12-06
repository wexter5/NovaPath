package dev.novapath.mixin;

import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.novapath.api.NovaPathApi;
import net.minecraft.client.gui.components.CommandSuggestions;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;

@Mixin(CommandSuggestions.class)
abstract class CommandSuggestionsMixin {
    @Shadow @Final private EditBox input;
    @Shadow private boolean keepSuggestions;
    @Shadow private CompletableFuture<Suggestions> pendingSuggestions;

    @Inject(method = "updateCommandInfo", at = @At("RETURN"))
    private void novaPathSuggestions(CallbackInfo ci) {
        String text = input.getValue();
        int cursor = input.getCursorPosition();
        if (keepSuggestions || !text.startsWith("#") || cursor < 1) {
            return;
        }
        String prefix = text.substring(0, cursor);
        int start = Math.max(1, prefix.lastIndexOf(' ') + 1);
        SuggestionsBuilder builder = new SuggestionsBuilder(prefix, start);
        NovaPathApi.suggest(prefix).forEach(builder::suggest);
        pendingSuggestions = builder.buildFuture();
    }
}
