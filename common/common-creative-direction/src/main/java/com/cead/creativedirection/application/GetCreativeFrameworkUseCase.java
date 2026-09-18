package com.cead.creativedirection.application;

import com.cead.creativedirection.domain.CreativeCatalog;
import com.cead.creativedirection.domain.CreativeSectorPrinciples;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * The one tool this product exposes: completes a creative brief from the sector+channel+assetType
 * catalog, without ever generating or storing an image, prompt, or brief itself. Two hard rules
 * drive every response:
 *
 * <ol>
 *   <li><b>The user's explicit choice always wins.</b> {@code userExplicitChoices} is echoed back
 *       verbatim as {@code userChoicesToPreserve}, completely unreinterpreted - this use case never
 *       inspects, validates, or filters it. {@code recommendedFramework} is always the full
 *       sector-level catalog framework regardless of what the user already gave; it is the calling
 *       LLM's job (not this use case's) to prefer the user's value over the catalog's suggestion
 *       for the same concern.
 *   <li><b>A brand mentioned in content is not a visual-identity instruction.</b> This use case
 *       never reads {@code contentIntent} at all - it is passed through only so a future, purely
 *       additive extension could use it, and today has zero effect on the returned framework. That
 *       is the mechanism by which "Haz un flyer anunciando que implementamos Palo Alto" cannot
 *       accidentally pull Palo Alto's colors into the response - there is no code path from
 *       free-text content to the catalog at all.
 * </ol>
 *
 * Inference here is deliberately controlled, not open-ended: every suggested value comes from the
 * sector's catalog entry or the small fixed channel/assetType modifier registries - never invented,
 * never sourced from a real brand's identity (see {@code creative-sectors-catalog.json}'s own
 * "abstract principles only" content).
 */
@Service
public class GetCreativeFrameworkUseCase {

    static final String REQUIRED_CAPABILITY = "IMAGE_GENERATION_OR_DESIGN_TOOL";

    private final CreativeCatalog catalog;

    public GetCreativeFrameworkUseCase(CreativeCatalog catalog) {
        this.catalog = catalog;
    }

    public CreativeFrameworkResult execute(GetCreativeFrameworkCommand command) {
        CreativeSectorPrinciples principles =
                catalog.findSector(command.sector())
                        // Unreachable once the catalog covers every Sector enum constant (verified
                        // by CreativeCatalogTest) - a fail-fast guard, not a user-facing path.
                        .orElseThrow(() -> new IllegalStateException("No catalog entry for sector " + command.sector()));

        ChannelCreativeModifiers.Modifiers channelMod = ChannelCreativeModifiers.forChannel(command.channel());
        AssetTypeCreativeModifiers.Modifiers assetMod = AssetTypeCreativeModifiers.forAssetType(command.assetType());

        RecommendedFramework framework =
                new RecommendedFramework(
                        principles.primaryPalette(),
                        principles.secondaryPalette(),
                        principles.accentOptions(),
                        principles.typographyDirections(),
                        merge(principles.composition(), channelMod.compositionNotes(), assetMod.compositionNotes()),
                        principles.visualDensity(),
                        merge(principles.backgroundTreatment(), channelMod.backgroundNotes()),
                        principles.imageDirection(),
                        principles.tone(),
                        merge(principles.spacing(), channelMod.spacingNotes()),
                        principles.contrast());

        List<String> hardRules = merge(principles.hardRules(), assetMod.hardRules());
        List<String> softRecommendations = merge(principles.softRecommendations(), List.of(channelMod.softRecommendation()));

        return new CreativeFrameworkResult(
                command.sector(),
                command.channel(),
                command.assetType(),
                command.userExplicitChoices(),
                framework,
                hardRules,
                softRecommendations,
                REQUIRED_CAPABILITY,
                CapabilityFallback.STANDARD);
    }

    @SafeVarargs
    private static List<String> merge(List<String>... lists) {
        var merged = new LinkedHashSet<String>();
        for (List<String> list : lists) {
            merged.addAll(list);
        }
        return new ArrayList<>(merged);
    }
}
