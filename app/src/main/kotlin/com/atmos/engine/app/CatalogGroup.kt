package com.atmos.engine.app

import com.atmos.engine.core.Source

private fun wallpapers(query: String, vararg extra: Pair<Source, String>): Map<Source, String> =
    mapOf(Source.WALLHAVEN to query, *extra)

internal enum class CatalogGroup(val en: String, val ru: String, val queries: Map<Source, String>) {
    LATEST("New arrivals", "Новинки", wallpapers("")),
    NATURE("Nature", "Природа", wallpapers("nature", Source.COMMONS to "nature")),
    NIGHT_CITY("Night cities", "Ночные города", wallpapers("city night")),
    FANTASY("Fantasy", "Фантастика", wallpapers("fantasy landscape", Source.OPENVERSE to "fantasy landscape")),
    SPACE("Space", "Космос", wallpapers("nebula", Source.NASA to "nebula")),
    MINIMALISM("Minimalism", "Минимализм", wallpapers("minimalism")),
    MOUNTAINS("Mountains", "Горы", wallpapers("mountains")),
    CYBERPUNK("Cyberpunk", "Киберпанк", wallpapers("cyberpunk")),
    OCEAN("Ocean", "Океан", wallpapers("ocean")),
    PIXEL_ART("Pixel art", "Пиксель-арт", wallpapers("pixel art")),
    WINTER("Winter", "Зима", wallpapers("snow winter landscape", Source.LIBRARY_OF_CONGRESS to "winter",
        Source.OPENVERSE to "snow winter landscape",
        Source.RIJKSMUSEUM to "snow winter landscape")),
    SAKURA("Cherry blossoms", "Сакура", wallpapers("sakura")),
    ABSTRACT("Abstract", "Абстракция", wallpapers("abstract")),
    FOREST("Forests", "Леса", wallpapers("forest")),
    DESERT("Deserts", "Пустыни", wallpapers("desert")),
    WILDLIFE("Wildlife", "Дикая природа", wallpapers("wildlife", Source.COMMONS to "wildlife")),
    AURORA("Northern lights", "Северное сияние", wallpapers("aurora", Source.NASA to "aurora")),
    ARCHITECTURE("Architecture", "Архитектура", wallpapers("architecture", Source.PUBLIC_DOMAIN_REVIEW to "alpine-architecture")),
    UNDERWATER("Underwater", "Подводный мир", wallpapers("underwater", Source.COMMONS to "underwater photography")),
    ANIME("Anime", "Аниме", wallpapers("anime")),
    AUTUMN("Autumn", "Осень", wallpapers("autumn")),
    WATERFALLS("Waterfalls", "Водопады", wallpapers("waterfall")),
    RAIN("Rain", "Дождь", wallpapers("rain")),
    CARS("Cars", "Автомобили", wallpapers("cars")),
    DARK("Dark backgrounds", "Тёмные обои", wallpapers("black minimal")),
    CLOUDS("Clouds", "Облака", wallpapers("clouds")),
    JAPAN("Japan", "Япония", wallpapers("japan", Source.CLEVELAND to "japanese landscape")),
    JAPANESE_PRINTS("Japanese prints", "Японские гравюры", mapOf(Source.MET to "ukiyo-e",
        Source.LIBRARY_OF_CONGRESS to "japanese-prints")),
    POSTERS("Vintage posters", "Винтажные плакаты", wallpapers("vintage poster", Source.LIBRARY_OF_CONGRESS to "travel-posters")),
    BOTANICAL("Botanical art", "Ботаника", mapOf(Source.RIJKSMUSEUM to "flowers",
        Source.PUBLIC_DOMAIN_REVIEW to "book-of-flower-studies", Source.MET to "botanical illustration")),
    GALAXIES("Galaxies", "Галактики", wallpapers("galaxy", Source.NASA to "galaxy")),
    TRAINS("Trains", "Поезда", wallpapers("train", Source.LIBRARY_OF_CONGRESS to "ride-the-rails")),
    GRADIENTS("Gradients", "Градиенты", wallpapers("gradient")),
    GAMES("Games", "Игры", wallpapers("video games")),
    MOVIES("Movies", "Кино", wallpapers("movies")),
    SPORTS("Sports", "Спорт", wallpapers("sports")),
}
