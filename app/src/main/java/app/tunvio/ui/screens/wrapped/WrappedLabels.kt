package app.tunvio.ui.screens.wrapped

import androidx.annotation.StringRes
import app.tunvio.R
import app.tunvio.data.wrapped.TimeBucket
import app.tunvio.data.wrapped.WrappedArchetype

@StringRes
fun WrappedArchetype.nameRes(): Int = when (this) {
    WrappedArchetype.NIGHT_OWL -> R.string.wrapped_archetype_night_owl
    WrappedArchetype.EARLY_BIRD -> R.string.wrapped_archetype_early_bird
    WrappedArchetype.REPEAT_OFFENDER -> R.string.wrapped_archetype_repeat_offender
    WrappedArchetype.LOYALIST -> R.string.wrapped_archetype_loyalist
    WrappedArchetype.EXPLORER -> R.string.wrapped_archetype_explorer
    WrappedArchetype.RESTLESS_SKIPPER -> R.string.wrapped_archetype_restless_skipper
    WrappedArchetype.ALL_ROUNDER -> R.string.wrapped_archetype_all_rounder
    WrappedArchetype.JUST_STARTING -> R.string.wrapped_starting_title
}

@StringRes
fun WrappedArchetype.descriptionRes(): Int = when (this) {
    WrappedArchetype.NIGHT_OWL -> R.string.wrapped_archetype_night_owl_desc
    WrappedArchetype.EARLY_BIRD -> R.string.wrapped_archetype_early_bird_desc
    WrappedArchetype.REPEAT_OFFENDER -> R.string.wrapped_archetype_repeat_offender_desc
    WrappedArchetype.LOYALIST -> R.string.wrapped_archetype_loyalist_desc
    WrappedArchetype.EXPLORER -> R.string.wrapped_archetype_explorer_desc
    WrappedArchetype.RESTLESS_SKIPPER -> R.string.wrapped_archetype_restless_skipper_desc
    WrappedArchetype.ALL_ROUNDER -> R.string.wrapped_archetype_all_rounder_desc
    WrappedArchetype.JUST_STARTING -> R.string.wrapped_starting_body
}

@StringRes
fun TimeBucket.peakLineRes(): Int = when (this) {
    TimeBucket.LATE_NIGHT -> R.string.wrapped_peak_late_night
    TimeBucket.EARLY_MORNING -> R.string.wrapped_peak_early_morning
    TimeBucket.MORNING -> R.string.wrapped_peak_morning
    TimeBucket.AFTERNOON -> R.string.wrapped_peak_afternoon
    TimeBucket.EVENING -> R.string.wrapped_peak_evening
    TimeBucket.NIGHT -> R.string.wrapped_peak_night
}
