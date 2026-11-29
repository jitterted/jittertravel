package dev.ted.jittertravel.application;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HomeCitiesTest {

    private static final HomeCities BAY_AREA =
            new HomeCities(List.of("San Francisco", "San Jose", "Oakland"));

    @Test
    void includesConfiguredCityIgnoringCase() {
        assertThat(BAY_AREA.includes("san francisco"))
                .as("'san francisco' is a home city regardless of case")
                .isTrue();
    }

    @Test
    void doesNotIncludeCityThatIsNotHome() {
        assertThat(BAY_AREA.includes("Amsterdam"))
                .as("Amsterdam is not a home city")
                .isFalse();
    }

    @Test
    void anAddedPlaceIsHomeAndTheSameLocationAsAConfiguredCity() {
        HomeCities homeArea = BAY_AREA.including(List.of("Redwood Shores"));

        assertThat(homeArea.includes("redwood shores"))
                .as("an added place is in the home area")
                .isTrue();
        assertThat(homeArea.sameLocation("Redwood Shores", "San Francisco"))
                .as("so driving there from San Francisco is not a journey")
                .isTrue();
    }

    @Test
    void addingPlacesLeavesTheConfiguredCitiesAlone() {
        BAY_AREA.including(List.of("Redwood Shores"));

        assertThat(BAY_AREA.includes("Redwood Shores"))
                .as("including returns a new home area and does not change this one")
                .isFalse();
    }

    @Test
    void theNameHomeIsCalledByStaysAConfiguredCity() {
        HomeCities homeArea = BAY_AREA.including(List.of("Redwood Shores"));

        assertThat(homeArea.primaryCity())
                .as("a gap into home still names San Francisco, not an added place")
                .isEqualTo("San Francisco");
    }

    @Test
    void anAddedPlaceIsAddedAndAConfiguredCityIsNot() {
        HomeCities homeArea = BAY_AREA.including(List.of("Redwood Shores"));

        assertThat(homeArea.isAdded(" redwood shores "))
                .as("added from the problem report, whatever its case or spacing")
                .isTrue();
        assertThat(homeArea.isAdded("Oakland"))
                .as("configured, so one of home's own names")
                .isFalse();
        assertThat(homeArea.isAdded("Denver"))
                .as("not home at all")
                .isFalse();
    }

    @Test
    void addedPlacesAloneGiveHomeNoName() {
        HomeCities onlyAdded = new HomeCities(List.of()).including(List.of("Redwood Shores"));

        assertThat(onlyAdded.isEmpty())
                .as("nothing configured, so nothing to split a trip at or band against")
                .isTrue();
        assertThat(onlyAdded.includes("Redwood Shores"))
                .isTrue();
    }

    @Test
    void configuredNamesAreTrimmed() {
        HomeCities homeCities = new HomeCities(List.of(" San Francisco ", "", "  "));

        assertThat(homeCities.includes("San Francisco"))
                .as("surrounding whitespace in the configured name is ignored")
                .isTrue();
    }

    @Test
    void twoDifferentHomeCitiesAreTheSameLocation() {
        assertThat(BAY_AREA.sameLocation("San Francisco", "San Jose"))
                .as("all home cities are one place for travel purposes")
                .isTrue();
    }

    @Test
    void homeCityAndNonHomeCityAreDifferentLocations() {
        assertThat(BAY_AREA.sameLocation("San Francisco", "Los Angeles"))
                .as("a home city and a non-home city are different places")
                .isFalse();
    }

    @Test
    void sameNameIsSameLocationIgnoringCase() {
        assertThat(BAY_AREA.sameLocation("amsterdam", "Amsterdam"))
                .as("identical names differing only in case are the same place")
                .isTrue();
    }

    /**
     * The bug this pins: {@code includes} has always trimmed and {@code sameLocation} did not, so a
     * city typed with a trailing space compared as a different city while rendering as the same
     * one — production reported "No travel — Hamburg → Hamburg" (2026-08-30).
     */
    @Test
    void sameLocationIgnoresSurroundingWhitespace() {
        assertThat(BAY_AREA.sameLocation("Hamburg ", "Hamburg"))
                .as("a stray space is invisible in the markup and must be invisible here")
                .isTrue();
    }

    @Test
    void primaryCityIsTheFirstConfiguredOneAsItWasConfigured() {
        assertThat(BAY_AREA.primaryCity())
                .as("the name reaches the page and a booking form, so it keeps its casing")
                .isEqualTo("San Francisco");
    }

    @Test
    void primaryCitySkipsBlankConfiguredEntries() {
        HomeCities homeCities = new HomeCities(List.of("  ", " San Jose ", "Oakland"));

        assertThat(homeCities.primaryCity())
                .as("a blank entry is not a city and cannot be the one we name")
                .isEqualTo("San Jose");
    }

    @Test
    void emptyHomeCitiesHaveNoPrimaryCity() {
        HomeCities noHome = new HomeCities(List.of());

        assertThat(noHome.primaryCity())
                .as("with no home configured there is no name to give home")
                .isEmpty();
    }

    @Test
    void emptyHomeCitiesIncludesNothing() {
        HomeCities noHome = new HomeCities(List.of());

        assertThat(noHome.includes("San Francisco"))
                .as("with no home cities configured, nothing is home")
                .isFalse();
    }

    @Test
    void emptyHomeCitiesComparesNamesOnly() {
        HomeCities noHome = new HomeCities(List.of());

        assertThat(noHome.sameLocation("San Francisco", "San Jose"))
                .as("with no home cities configured, only matching names are the same place")
                .isFalse();
    }
}
