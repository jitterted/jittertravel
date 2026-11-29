package dev.ted.jittertravel.application;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The cities that count as "home". Nights spent at home need no hotel, and any two home cities
 * are the same place for travel purposes (the Bay Area's SFO, SJC, and OAK are interchangeable
 * departure/arrival airports for the same trip).
 * <p>
 * An empty instance is inert: {@link #includes} is always false and {@link #sameLocation} is a
 * plain case-insensitive name comparison.
 */
public class HomeCities {

    // Every home name, configured and added, lowercased for comparison.
    private final Set<String> cities = new LinkedHashSet<>();
    // The configured ones alone: they name home out loud, and only they are airports' cities.
    private final Set<String> configuredCities = new LinkedHashSet<>();
    private final List<String> asConfigured;

    public HomeCities(Collection<String> cityNames) {
        this(cityNames, List.of());
    }

    private HomeCities(Collection<String> configuredNames, Collection<String> addedPlaces) {
        this.asConfigured = cleaned(configuredNames);
        asConfigured.stream()
                .map(String::toLowerCase)
                .forEach(configuredCities::add);
        cities.addAll(configuredCities);
        cleaned(addedPlaces).stream()
                .map(String::toLowerCase)
                .forEach(cities::add);
    }

    private static List<String> cleaned(Collection<String> names) {
        return names.stream()
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .toList();
    }

    /**
     * The one home city to <em>name</em> when the schedule has to say "home" out loud — the first
     * configured, with the casing it was configured in, because everything else here is lowercased
     * for comparison and "san jose" has no business on the page.
     * <p>
     * Which one it is barely matters and is settled by the order in {@code jittertravel.home-cities}:
     * they are interchangeable for travel by the definition above, so a gap reported into any of
     * them is the same gap, and the name only has to be a real city that a booking form will accept
     * as a prefill. {@code ""} when no home is configured — a caller that intends to name home must
     * ask {@link #isEmpty()} first.
     */
    public String primaryCity() {
        return asConfigured.isEmpty() ? "" : asConfigured.getFirst();
    }

    /**
     * The home area: these cities plus the places Ted added from the problem report
     * ({@code docs/HomeAreaPlan.md} D3). The added places are home for {@link #includes} and
     * {@link #sameLocation}, but they never name home: {@link #primaryCity()} stays a configured
     * city, and {@link #isAdded} tells the two apart.
     */
    public HomeCities including(Collection<String> addedPlaces) {
        return new HomeCities(asConfigured, addedPlaces);
    }

    /** The cities as configured, trimmed, in their configured order and casing. */
    public List<String> configured() {
        return asConfigured;
    }

    public boolean includes(String city) {
        return city != null && cities.contains(city.trim().toLowerCase());
    }

    /**
     * In the home area because Ted added it, not because it is configured. A gap leaving such a
     * place is named for home, since a town like Redwood Shores has no airport to book from
     * (Q11 of docs/HomeAreaPlan.md).
     */
    public boolean isAdded(String city) {
        return includes(city) && !configuredCities.contains(city.trim().toLowerCase());
    }

    /**
     * No home is configured at all. A reader that asks "is he away?" has no answer to give in
     * that case — {@link #includes} says no to every city, which would read as "away, always" —
     * so it wants to know, rather than to ask city by city.
     * <p>
     * Configured is what counts: added places alone give home no name ({@link #primaryCity()} is
     * {@code ""}), so a schedule with places added but nothing configured still has no home to
     * split a trip at or to band against.
     */
    public boolean isEmpty() {
        return configuredCities.isEmpty();
    }

    /**
     * Whether two city names mean the same place. Surrounding whitespace is ignored, exactly as
     * {@link #includes} above already ignores it: a name that renders identically in the markup
     * has to compare identically here, or the schedule reports a journey from a city to itself.
     */
    public boolean sameLocation(String cityA, String cityB) {
        return cityA.trim().equalsIgnoreCase(cityB.trim())
               || (includes(cityA) && includes(cityB));
    }
}
