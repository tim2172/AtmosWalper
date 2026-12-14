package com.atmos.engine.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val sceneJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Serializable enum class EffectKind {
    SNOW, RAIN, FOG, STORM, SAKURA, LEAVES, EMBERS, SPACE, FIREFLIES, POLLEN, BUBBLES, SAND,
    AURORA, LIGHTS, CLOUDS, SUNRAYS
}

@Serializable enum class Quality { ECO, BALANCED, ULTRA, ADAPTIVE }

@Serializable data class Backdrop(
    val file: String? = null, val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f,
    val rotation: Float = 0f, val fill: Boolean = true, val brightness: Float = 0f,
    val contrast: Float = 1f, val saturation: Float = 1f, val dim: Float = 0f, val blur: Float = 0f,
    val temperature: Float = 0f, val vignette: Float = .18f,
    val attribution: Attribution? = null,
    val depthMap: String? = null,
    val surfaceMask: String? = null,
)

@Serializable data class Attribution(
    val title: String, val artist: String, val source: String, val license: String,
    val licenseUrl: String, val original: String,
)

@Serializable data class Layer(
    val kind: EffectKind = EffectKind.SNOW, val enabled: Boolean = true,
    val intensity: Float = .76f, val count: Int = 750, val minSize: Float = .025f,
    val maxSize: Float = .13f, val speed: Float = 1f, val wind: Float = .28f,
    val direction: Float = .5f, val gusts: Float = .34f, val turbulence: Float = .62f,
    val spin: Float = .8f, val depth: Float = 1f, val opacity: Float = .74f,
    val color: Int = 0xe5f3ff, val brightness: Float = 1f, val sparkle: Float = .26f,
    val focus: Float = .45f, val nearBlur: Float = .6f, val accumulate: Boolean = false,
    val secondary: Float = .4f, val variant: Int = 0, val gustFrequency: Float = .45f,
)

@Serializable data class Scene(
    val background: Backdrop = Backdrop(), val layers: List<Layer> = listOf(Layer()),
    val quality: Quality = Quality.ADAPTIVE, val fps: Int = 0,
    val parallax: Float = .32f, val particleTilt: Float = .46f, val touch: Float = .65f,
    val temperature: Float = 0f, val motionBlur: Float = .35f,
)

fun defaultLayer(kind: EffectKind): Layer = when (kind) {
    EffectKind.SNOW -> Layer()
    EffectKind.RAIN -> Layer(kind, count = 850, minSize = .013f, maxSize = .048f, speed = 1.6f, color = 0xb6d0e5)
    EffectKind.SAKURA -> Layer(kind, count = 220, minSize = .05f, maxSize = .18f, speed = .62f, color = 0xffa9c9)
    EffectKind.LEAVES -> Layer(kind, count = 170, minSize = .06f, maxSize = .21f, speed = .75f, color = 0xd89449)
    EffectKind.EMBERS -> Layer(kind, count = 290, minSize = .014f, maxSize = .06f, color = 0xff8c39)
    EffectKind.SPACE -> Layer(kind, count = 640, minSize = .013f, maxSize = .046f, speed = .5f, color = 0xd8e4ff)
    EffectKind.FIREFLIES -> Layer(kind, count = 110, minSize = .02f, maxSize = .058f, color = 0xfbe49d)
    EffectKind.POLLEN -> Layer(kind, count = 310, minSize = .012f, maxSize = .042f, color = 0xf8d7a1)
    EffectKind.BUBBLES -> Layer(kind, count = 125, minSize = .045f, maxSize = .25f, color = 0xacedff)
    EffectKind.SAND -> Layer(kind, count = 1300, minSize = .009f, maxSize = .045f, wind = 1.2f, color = 0xe9b681)
    EffectKind.LIGHTS -> Layer(kind, count = 165, minSize = .04f, maxSize = .16f, color = 0xb3cfff)
    EffectKind.FOG -> Layer(kind, color = 0xb5c6d4, intensity = .40f)
    EffectKind.STORM -> Layer(kind, color = 0xcddaff, intensity = .58f, secondary = .20f)
    EffectKind.AURORA -> Layer(kind, color = 0x64ffbd, intensity = .55f)
    EffectKind.CLOUDS -> Layer(kind, color = 0xc1d1e3, intensity = .42f)
    EffectKind.SUNRAYS -> Layer(kind, color = 0xffdc9c, intensity = .38f)
}

fun Scene.validated(): Scene = copy(
    background = background.copy(
        file = background.file?.takeIf(::isImageKey), zoom = background.zoom.coerceIn(1f, 5f),
        x = background.x.coerceIn(-1f, 1f), y = background.y.coerceIn(-1f, 1f),
        rotation = ((background.rotation % 360f) + 540f) % 360f - 180f, brightness = background.brightness.coerceIn(-.5f, .5f),
        contrast = background.contrast.coerceIn(.4f, 2f), saturation = background.saturation.coerceIn(0f, 2f),
        dim = background.dim.unit(), blur = background.blur.unit(),
        temperature = background.temperature.coerceIn(-1f, 1f), vignette = background.vignette.unit(),
        depthMap = background.depthMap?.takeIf(::isImageKey), surfaceMask = background.surfaceMask?.takeIf(::isImageKey),
    ),
    layers = layers.distinctBy { it.kind }.take(EffectKind.entries.size).map { layer ->
        val min = layer.minSize.coerceIn(.008f, .32f)
        layer.copy(intensity = layer.intensity.unit(), count = layer.count.coerceIn(20, 3000),
            minSize = min, maxSize = layer.maxSize.coerceIn(min, .42f), speed = layer.speed.coerceIn(.05f, 3f),
            wind = layer.wind.coerceIn(0f, 2.4f), direction = layer.direction.coerceIn(-3.142f, 3.142f),
            gusts = layer.gusts.unit(), turbulence = layer.turbulence.coerceIn(0f, 2f), spin = layer.spin.coerceIn(0f, 3f),
            depth = layer.depth.coerceIn(.2f, 1.6f), opacity = layer.opacity.unit(), color = layer.color and 0xffffff,
            brightness = layer.brightness.coerceIn(.1f, 2f), sparkle = layer.sparkle.unit(), focus = layer.focus.unit(),
            nearBlur = layer.nearBlur.unit(), secondary = layer.secondary.unit(), variant = layer.variant.coerceIn(0, 8),
            gustFrequency = layer.gustFrequency.unit())
    },
    fps = if (fps == 0) 0 else fps.coerceIn(15, 120), parallax = parallax.unit(),
    particleTilt = particleTilt.unit(), touch = touch.unit(), temperature = temperature.coerceIn(-1f, 1f),
    motionBlur = motionBlur.unit(),
)

private fun Float.unit() = coerceIn(0f, 1f)
private val imageKey = Regex("[a-f0-9]{64}\\.image")
fun isImageKey(name: String) = imageKey.matches(name)

enum class Source(val display: String) {
    COMMONS("Wikimedia Commons"), OPENVERSE("Openverse"), NASA("NASA"),
    CLEVELAND("Cleveland Museum of Art"), RIJKSMUSEUM("Rijksmuseum"), WALLHAVEN("Wallhaven"),
    MET("The Metropolitan Museum of Art"),
    // Kept to read saved images and history from version 1.0.7.
    ESA_HUBBLE("ESA/Hubble"), ESA_WEBB("ESA/Webb"),
    LIBRARY_OF_CONGRESS("Library of Congress"), PUBLIC_DOMAIN_REVIEW("The Public Domain Review"),
}

data class CatalogImage(
    val id: String, val title: String, val artist: String, val source: Source, val license: String,
    val licenseUrl: String, val landing: String, val original: String, val width: Int, val height: Int,
    val thumbnail: String, val category: String,
) {
    val attribution get() = Attribution(title, artist, source.display, license, licenseUrl, landing)
}

enum class Resolution(val pixels: Int) { ANY(0), FULL_HD(1920), QHD(2560), UHD(3840) }

data class Category(val en: String, val ru: String, val query: String = en)
val categories = listOf(
    Category("Winter", "Зима", "snow winter landscape"), Category("New Year", "Новый год", "christmas snow"),
    Category("Space", "Космос", "nebula"), Category("Planets", "Планеты", "planet"), Category("Galaxies", "Галактики", "galaxy"),
    Category("Nature", "Природа", "nature landscape"), Category("Forests", "Леса", "forest"), Category("Mountains", "Горы", "mountains"),
    Category("Oceans", "Океаны", "ocean"), Category("Waterfalls", "Водопады", "waterfall"), Category("Cities", "Города", "city skyline"),
    Category("Night cities", "Ночные города", "city night"), Category("Cyberpunk", "Киберпанк"), Category("Futurism", "Футуризм"),
    Category("Sci-fi", "Научная фантастика", "science fiction art"), Category("Fantasy", "Фэнтези", "fantasy illustration"),
    Category("Anime", "Аниме"), Category("Japan", "Япония"), Category("Sakura", "Сакура", "cherry blossom"),
    Category("Autumn", "Осень"), Category("Spring", "Весна"), Category("Summer", "Лето"), Category("Animals", "Животные"),
    Category("Cars", "Автомобили"), Category("Abstract", "Абстракция"), Category("Minimalism", "Минимализм"),
    Category("AMOLED", "AMOLED", "black minimal background"), Category("Dark", "Тёмные обои", "dark landscape"),
    Category("Holidays", "Праздники"),
)
