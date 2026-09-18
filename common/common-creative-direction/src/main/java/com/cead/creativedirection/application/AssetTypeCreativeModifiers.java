package com.cead.creativedirection.application;

import com.cead.creativedirection.domain.AssetType;
import java.util.List;
import java.util.Map;

/** Small, fixed per-assetType creative notes - see {@link ChannelCreativeModifiers}'s javadoc for why this is a plain registry, not a JSON catalog. */
final class AssetTypeCreativeModifiers {

    record Modifiers(List<String> compositionNotes, List<String> hardRules) {}

    private static final Map<AssetType, Modifiers> MODIFIERS =
            Map.of(
                    AssetType.STATIC_IMAGE,
                    new Modifiers(List.of(), List.of()),
                    AssetType.CAROUSEL,
                    new Modifiers(
                            List.of("Design each frame to work individually AND as part of a coherent sequence"),
                            List.of("Maintain the same palette, typography, and tone across every frame of the carousel")));

    private AssetTypeCreativeModifiers() {}

    static Modifiers forAssetType(AssetType assetType) {
        Modifiers modifiers = MODIFIERS.get(assetType);
        if (modifiers == null) {
            throw new IllegalStateException("No creative modifiers registered for assetType " + assetType);
        }
        return modifiers;
    }
}
