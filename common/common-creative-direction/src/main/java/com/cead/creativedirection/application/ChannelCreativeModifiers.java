package com.cead.creativedirection.application;

import com.cead.creativedirection.domain.Channel;
import java.util.List;
import java.util.Map;

/**
 * Small, fixed per-channel creative conventions (composition/background/spacing notes,
 * plus a soft recommendation) - unlike sectors, the product spec only asks for sector
 * extensibility ("como anadir un nuevo sector creativo"), not channel extensibility, so this is a
 * plain in-code registry rather than a second JSON catalog. Genuinely a design decision, not
 * laziness: channels are a closed, stable V1 set (see {@link Channel}).
 */
final class ChannelCreativeModifiers {

    record Modifiers(List<String> compositionNotes, List<String> backgroundNotes, List<String> spacingNotes, String softRecommendation) {}

    private static final Map<Channel, Modifiers> MODIFIERS =
            Map.of(
                    Channel.LINKEDIN,
                    new Modifiers(
                            List.of("Professional landscape framing (roughly 1.91:1) with safe margins for headline text overlay"),
                            List.of("Clean, uncluttered backgrounds that keep focus on the message"),
                            List.of("Generous whitespace around text elements for readability at feed thumbnail size"),
                            "Favor a corporate-credible tone appropriate for a professional feed"),
                    Channel.INSTAGRAM,
                    new Modifiers(
                            List.of("Square (1:1) or vertical (4:5) framing with a bold central focal point"),
                            List.of("Visually striking backgrounds that stop the scroll"),
                            List.of("Tighter, more dynamic spacing than a professional feed - Instagram favors visual density"),
                            "Favor a more expressive, visually bold tone appropriate for a fast-scrolling feed"),
                    Channel.WEB,
                    new Modifiers(
                            List.of("Flexible, responsive-safe framing (wide hero or flexible aspect ratio)"),
                            List.of("Backgrounds that work at both large hero size and smaller responsive breakpoints"),
                            List.of("Balanced spacing that scales across device sizes"),
                            "Favor a tone consistent with a broader web/brand presence, not a single social post"));

    private ChannelCreativeModifiers() {}

    static Modifiers forChannel(Channel channel) {
        Modifiers modifiers = MODIFIERS.get(channel);
        if (modifiers == null) {
            throw new IllegalStateException("No creative modifiers registered for channel " + channel);
        }
        return modifiers;
    }
}
