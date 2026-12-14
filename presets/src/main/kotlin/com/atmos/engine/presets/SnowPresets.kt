package com.atmos.engine.presets

import com.atmos.engine.core.Quality
import com.atmos.engine.core.Scene
import com.atmos.engine.core.Layer

data class SnowPreset(val en: String, val ru: String, val snow: Layer, val quality: Quality = Quality.ADAPTIVE)

val snowPresets = listOf(
    SnowPreset("Light snow", "Лёгкий снег", Layer(count = 370, speed = .65f, wind = .10f, intensity = .65f)),
    SnowPreset("Christmas snow", "Рождественский снег", Layer(count = 950, maxSize = .16f, color = 0xfff2dc, sparkle = .39f, accumulate = true)),
    SnowPreset("Natural snowfall", "Реалистичный снегопад", Layer()),
    SnowPreset("Large flakes", "Крупные хлопья", Layer(count = 580, minSize = .047f, maxSize = .27f, variant = 6, speed = .58f)),
    SnowPreset("Blizzard", "Метель", Layer(count = 1550, maxSize = .09f, wind = 1.65f, gusts = .73f, turbulence = 1.38f)),
    SnowPreset("Snowstorm", "Снежная буря", Layer(count = 2300, intensity = .88f, wind = 2.25f, gusts = .92f, speed = 1.5f, turbulence = 1.61f)),
    SnowPreset("Ice dust", "Ледяная пыль", Layer(count = 1400, minSize = .013f, maxSize = .059f, variant = 7, opacity = .54f)),
    SnowPreset("Crystal snow", "Кристаллический снег", Layer(count = 530, maxSize = .19f, variant = 2, sparkle = .54f)),
    SnowPreset("Cinematic snow", "Кинематографический снег", Layer(count = 1020, maxSize = .23f, depth = 1.52f, focus = .79f, nearBlur = .92f), Quality.ULTRA),
)

fun SnowPreset.applyTo(scene: Scene) = scene.copy(
    layers = if (scene.layers.any { it.kind == snow.kind }) scene.layers.map { if (it.kind == snow.kind) snow else it } else scene.layers + snow,
    quality = quality,
)
