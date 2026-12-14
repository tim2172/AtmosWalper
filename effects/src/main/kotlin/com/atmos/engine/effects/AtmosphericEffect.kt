package com.atmos.engine.effects

import com.atmos.engine.core.EffectKind
import com.atmos.engine.particles.Motion

interface AtmosphericEffect {
    val kind: EffectKind
    val pass: Int
    val motion: Motion? get() = null
    val overlay: Int get() = 0
}

private data class ParticleEffect(
    override val kind: EffectKind, override val pass: Int, override val motion: Motion,
    override val overlay: Int = 0,
) : AtmosphericEffect

private data class ScreenEffect(override val kind: EffectKind, override val pass: Int) : AtmosphericEffect

val atmosphericEffects: Map<EffectKind, AtmosphericEffect> = listOf(
    ParticleEffect(EffectKind.SNOW, 0, Motion(-1.05f, 1.48f, 1.3f, 1f), 9),
    ParticleEffect(EffectKind.RAIN, 1, Motion(-8.6f, 1.6f, 1.25f, .06f), 6),
    ScreenEffect(EffectKind.FOG, 1), ScreenEffect(EffectKind.STORM, 2),
    ParticleEffect(EffectKind.SAKURA, 2, Motion(-.95f, 1.23f, 1.45f, 1.3f)),
    ParticleEffect(EffectKind.LEAVES, 3, Motion(-1.38f, 1.25f, 1.65f, 1.15f)),
    ParticleEffect(EffectKind.EMBERS, 4, Motion(1.12f, 1.48f, 1.15f, .4f)),
    ParticleEffect(EffectKind.SPACE, 5, Motion(-.12f, 1.4f, .45f, .5f), 7),
    ParticleEffect(EffectKind.FIREFLIES, 6, Motion(.08f, 1.2f, 1.1f, .2f)),
    ParticleEffect(EffectKind.POLLEN, 7, Motion(-.14f, 1.15f, 1.26f, .2f)),
    ParticleEffect(EffectKind.BUBBLES, 8, Motion(.74f, 1.35f, .9f, .18f)),
    ParticleEffect(EffectKind.SAND, 9, Motion(-.35f, 1.24f, 1.8f, .2f), 8),
    ScreenEffect(EffectKind.AURORA, 3),
    ParticleEffect(EffectKind.LIGHTS, 10, Motion(.13f, 1.32f, .7f, .18f)),
    ScreenEffect(EffectKind.CLOUDS, 4), ScreenEffect(EffectKind.SUNRAYS, 5),
).associateBy { it.kind }
