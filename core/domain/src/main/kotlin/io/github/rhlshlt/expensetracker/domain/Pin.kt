package io.github.rhlshlt.expensetracker.domain

import java.time.Duration

const val PIN_LENGTH = 6

/** Wrong tries allowed before each further one means waiting. */
const val FREE_PIN_TRIES = 5

fun isCompletePin(text: String): Boolean = text.length == PIN_LENGTH && text.all { it in '0'..'9' }

/** The first PINs anyone would try: 111111, 123456, 654321. */
fun isObviousPin(pin: String): Boolean {
    val steps = pin.zipWithNext { a, b -> b - a }.distinct()
    return steps.size == 1 && steps.single() in -1..1
}

/** How long to wait after this many wrong tries in a row. Makes trying every PIN hopeless. */
fun waitAfterWrongPins(count: Int): Duration = when {
    count < FREE_PIN_TRIES -> Duration.ZERO
    count == FREE_PIN_TRIES -> Duration.ofSeconds(30)
    count == FREE_PIN_TRIES + 1 -> Duration.ofMinutes(1)
    count == FREE_PIN_TRIES + 2 -> Duration.ofMinutes(5)
    count == FREE_PIN_TRIES + 3 -> Duration.ofMinutes(15)
    else -> Duration.ofHours(1)
}
