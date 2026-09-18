package com.cead.creativedirection.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.cead.creativedirection.domain.AssetType;
import com.cead.creativedirection.domain.Channel;
import com.cead.creativedirection.domain.CreativeCatalog;
import com.cead.creativedirection.domain.Sector;
import com.cead.creativedirection.domain.UserExplicitChoices;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GetCreativeFrameworkUseCaseTest {

    private final CreativeCatalog catalog = CreativeCatalog.loadDefault();
    private final GetCreativeFrameworkUseCase useCase = new GetCreativeFrameworkUseCase(catalog);

    @Test
    void cybersecuritySectorReturnsItsOwnCatalogFramework() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.CYBERSECURITY, Channel.LINKEDIN, null, null, null));

        assertThat(result.sector()).isEqualTo(Sector.CYBERSECURITY);
        assertThat(result.recommendedFramework().primaryPalette()).anyMatch(s -> s.toLowerCase().contains("blue"));
        assertThat(result.hardRules()).anyMatch(s -> s.toLowerCase().contains("guaranteed"));
    }

    @Test
    void healthSectorReturnsItsOwnCatalogFramework() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.WEB, null, null, null));

        assertThat(result.sector()).isEqualTo(Sector.HEALTH);
        assertThat(result.hardRules()).anyMatch(s -> s.toLowerCase().contains("medical claim"));
    }

    @Test
    void artCultureSectorReturnsItsOwnCatalogFramework() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.ART_CULTURE, Channel.INSTAGRAM, null, null, null));

        assertThat(result.sector()).isEqualTo(Sector.ART_CULTURE);
        assertThat(result.hardRules()).anyMatch(s -> s.toLowerCase().contains("existing artist"));
    }

    @Test
    void assetTypeDefaultsToStaticImageWhenOmitted() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.WEB, null, null, null));

        assertThat(result.assetType()).isEqualTo(AssetType.STATIC_IMAGE);
    }

    @Test
    void carouselOnlyAppliesItsExtraGuidanceWhenExplicitlyRequested() {
        var staticResult = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.WEB, AssetType.STATIC_IMAGE, null, null));
        var carouselResult = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.WEB, AssetType.CAROUSEL, null, null));

        assertThat(staticResult.hardRules()).noneMatch(s -> s.toLowerCase().contains("every frame"));
        assertThat(carouselResult.hardRules()).anyMatch(s -> s.toLowerCase().contains("every frame"));
    }

    @Test
    void linkedInChannelAppliesItsOwnCompositionAndToneNotes() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.CYBERSECURITY, Channel.LINKEDIN, null, null, null));

        assertThat(result.recommendedFramework().composition()).anyMatch(s -> s.contains("1.91:1"));
        assertThat(result.softRecommendations()).anyMatch(s -> s.toLowerCase().contains("professional feed"));
    }

    @Test
    void instagramChannelAppliesItsOwnCompositionAndToneNotes() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.ART_CULTURE, Channel.INSTAGRAM, null, null, null));

        assertThat(result.recommendedFramework().composition()).anyMatch(s -> s.contains("1:1"));
        assertThat(result.softRecommendations()).anyMatch(s -> s.toLowerCase().contains("scrolling feed"));
    }

    @Test
    void webChannelAppliesItsOwnCompositionAndToneNotes() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.WEB, null, null, null));

        assertThat(result.recommendedFramework().composition()).anyMatch(s -> s.toLowerCase().contains("responsive"));
        assertThat(result.softRecommendations()).anyMatch(s -> s.toLowerCase().contains("brand presence"));
    }

    @Test
    void explicitColorChoiceIsPreservedVerbatimAndNeverMergedIntoTheCatalogPalette() {
        var choices = new UserExplicitChoices(List.of("#FF00AA"), List.of(), null, Map.of());

        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.CYBERSECURITY, Channel.LINKEDIN, null, choices, null));

        assertThat(result.userChoicesToPreserve().colors()).containsExactly("#FF00AA");
        assertThat(result.recommendedFramework().primaryPalette()).doesNotContain("#FF00AA");
    }

    @Test
    void explicitTypographyChoiceIsPreservedVerbatim() {
        var choices = new UserExplicitChoices(List.of(), List.of("Futura"), null, Map.of());

        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.WEB, null, choices, null));

        assertThat(result.userChoicesToPreserve().fonts()).containsExactly("Futura");
    }

    @Test
    void gapsAreCompletedFromTheSectorCatalogWhenNoExplicitChoiceIsGiven() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.ART_CULTURE, Channel.WEB, null, null, null));

        assertThat(result.recommendedFramework().secondaryPalette()).isNotEmpty();
        assertThat(result.recommendedFramework().accentOptions()).isNotEmpty();
        assertThat(result.recommendedFramework().typographyDirections()).isNotEmpty();
    }

    @Test
    void aBrandNamedInContentIntentNeverChangesTheReturnedFramework() {
        var withBrand =
                useCase.execute(
                        new GetCreativeFrameworkCommand(
                                Sector.CYBERSECURITY, Channel.LINKEDIN, null, null, "Announce that we now implement Palo Alto Networks"));
        var withoutBrand = useCase.execute(new GetCreativeFrameworkCommand(Sector.CYBERSECURITY, Channel.LINKEDIN, null, null, null));

        assertThat(withBrand.recommendedFramework()).isEqualTo(withoutBrand.recommendedFramework());
        assertThat(withBrand.hardRules()).isEqualTo(withoutBrand.hardRules());
    }

    @Test
    void requiredCapabilityIsAlwaysPresentAndNamesNoSpecificVendor() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.INSTAGRAM, null, null, null));

        assertThat(result.requiredCapability()).isEqualTo("IMAGE_GENERATION_OR_DESIGN_TOOL");
    }

    /**
     * Closes the gap found on review: requiredCapability alone told the LLM WHAT it needs but not
     * WHAT TO DO if it's missing. Confirms the structured fallback instruction is always present and
     * never permits faking generation or substituting text for the actual visual asset - without the
     * backend ever attempting to detect what capability the caller actually has (that stays entirely
     * client-side, unchanged architectural principle).
     */
    @Test
    void capabilityFallbackInstructsInformUserAndStopAndNeverAllowsFakingOrTextSubstitution() {
        var result = useCase.execute(new GetCreativeFrameworkCommand(Sector.ART_CULTURE, Channel.WEB, null, null, null));

        assertThat(result.capabilityFallback().whenUnavailable()).isEqualTo("INFORM_USER_AND_STOP_GENERATION");
        assertThat(result.capabilityFallback().allowFakeGeneration()).isFalse();
        assertThat(result.capabilityFallback().allowTextOnlySubstituteAsFinalAsset()).isFalse();
    }

    @Test
    void capabilityFallbackIsIdenticalAcrossEveryRequestNeverDerivedFromInput() {
        var first = useCase.execute(new GetCreativeFrameworkCommand(Sector.CYBERSECURITY, Channel.LINKEDIN, null, null, null));
        var second = useCase.execute(new GetCreativeFrameworkCommand(Sector.HEALTH, Channel.INSTAGRAM, AssetType.CAROUSEL, null, "unrelated content"));

        assertThat(first.capabilityFallback()).isEqualTo(second.capabilityFallback());
    }
}
