/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2024-2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.screens.workout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.librefit.db.entity.ExerciseDC
import org.librefit.db.relations.ExerciseWithSets
import org.librefit.db.relations.WorkoutWithExercisesAndSets
import org.librefit.db.repository.DatasetRepository
import org.librefit.db.repository.UserPreferencesRepository
import org.librefit.db.repository.WorkoutRepository
import org.librefit.enums.PebbleCommand
import org.librefit.enums.PreviousPerformanceSet
import org.librefit.enums.SetMode
import org.librefit.enums.WorkoutState
import org.librefit.enums.exercise.Category
import org.librefit.enums.exercise.Equipment
import org.librefit.helpers.PebbleSync
import org.librefit.models.RepRange
import org.librefit.models.Weight
import org.librefit.nav.Route
import org.librefit.services.WorkoutService
import org.librefit.services.WorkoutServiceManager
import org.librefit.ui.models.NextInSuperset
import org.librefit.ui.models.UiExercise
import org.librefit.ui.models.UiExerciseWithSets
import org.librefit.ui.models.UiSet
import org.librefit.ui.models.UiWorkout
import org.librefit.ui.models.UiWorkoutWithExercisesAndSets
import org.librefit.ui.models.currentSet
import org.librefit.ui.models.lastCompletedSetId
import org.librefit.ui.models.mappers.toEntity
import org.librefit.ui.models.mappers.toUi
import org.librefit.ui.models.moveExercise
import org.librefit.ui.models.nextInSupersetRound
import org.librefit.ui.models.pebbleStatus
import org.librefit.ui.models.prefilledFrom
import org.librefit.ui.models.FAILED_SET_EXTRA_REST
import org.librefit.ui.models.restTimeAfterCompleting
import org.librefit.ui.models.restTimeAfterFailing
import org.librefit.ui.models.withAmrap
import org.librefit.ui.models.withNormalizedExercisePositions
import org.librefit.ui.models.withRoutineEdits
import org.librefit.util.Deload
import org.librefit.util.RepProgression
import org.librefit.util.WeightProgression
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

@OptIn(FlowPreview::class)
class WorkoutScreenViewModel(
    route: Route.WorkoutScreen,
    private val userPreferences: UserPreferencesRepository,
    private val workoutServiceManager: WorkoutServiceManager,
    private val workoutRepository: WorkoutRepository,
    private val datasetRepository: DatasetRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val mainDispatcher: CoroutineDispatcher,
    private val pebbleSync: PebbleSync,
) : ViewModel() {

    private val _idsOfSetsWithStopwatchNotStartedAtLeastOnce =
        MutableStateFlow<Set<Long>>(emptySet())
    val idsOfSetsWithStopwatchNotStartedAtLeastOnce =
        _idsOfSetsWithStopwatchNotStartedAtLeastOnce.asStateFlow()

    private val _idSetWithRunningStopwatch = MutableStateFlow<Long?>(null)
    val idSetWithRunningStopwatch = _idSetWithRunningStopwatch.asStateFlow()

    fun updateIdSetWithRunningStopwatch(setId: Long?) {
        _idSetWithRunningStopwatch.update { setId }
    }

    private suspend fun startSetStopwatch(set: UiSet) {
        val startTime = System.currentTimeMillis()
        val id = set.id
        val initialElapsedTime = if (id in idsOfSetsWithStopwatchNotStartedAtLeastOnce.value) {
            _idsOfSetsWithStopwatchNotStartedAtLeastOnce.update { set ->
                set.filter { it != id }.toSet()
            }
            0
        } else {
            set.elapsedTime
        }

        // The loop is infinite, but the coroutine will be stopped when its Job is canceled
        while (true) {
            val currentTime = System.currentTimeMillis()
            val newElapsedTime = initialElapsedTime + ((currentTime - startTime) / 1000)

            updateSetTime(newElapsedTime.toInt(), set.id)

            delay(1000.milliseconds)
        }
    }

    private val workoutId = route.workoutId


    private val _workout = MutableStateFlow(UiWorkout())
    val workout = _workout.asStateFlow()

    private val _exercises = MutableStateFlow<List<UiExerciseWithSets>>(emptyList())
    val exercises = _exercises.asStateFlow()

    val previousPerformances: StateFlow<List<List<PreviousPerformanceSet>>> =
        combine(exercises, workout) { list, w -> previousPerformancesOf(list, w) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    /** Whether a routine exists for each routine id looked up, refer to [isFromRoutine] */
    private val routineExistence = mutableMapOf<Long, Boolean>()

    /** Whether the workout was started from a routine, as opposed to an empty workout */
    private suspend fun isFromRoutine(w: UiWorkout): Boolean =
        routineExistence.getOrPut(w.routineId) {
            workoutRepository.getRoutineFromRoutineID(w.routineId).id != 0L
        }

    /**
     * Finds the previous performance of [eWs] in the latest completed workout of the same routine,
     * so the weights carry over from one session of a routine to the next, and are not mixed up
     * with what was lifted for the same exercise in other routines.
     *
     * When the exercise appears more than once in the workout, e.g. a heavy and a light block of
     * the same lift, each occurrence is matched with the same occurrence of the previous session,
     * and an occurrence the previous session did not have has no previous performance.
     *
     * A routine that has never been completed with this exercise has no previous performance.
     * Only a workout without a routine, i.e. an empty workout, falls back to the latest workout
     * with that exercise.
     */
    private suspend fun previousSessionOf(eWs: UiExerciseWithSets, w: UiWorkout): ExerciseWithSets? =
        previousSessionsOf(eWs, w, limit = 1).firstOrNull()

    /**
     * The previous sessions of [eWs], the latest first, at most [limit] of them, matched as
     * [previousSessionOf] does.
     */
    private suspend fun previousSessionsOf(
        eWs: UiExerciseWithSets,
        w: UiWorkout,
        limit: Int
    ): List<ExerciseWithSets> {
        val idExerciseDC = eWs.exerciseDC.id
        val list = workoutRepository.getCompletedWorkoutsWithExercisesWithIdExerciseDC(
            idExerciseDC = idExerciseDC
        ).firstOrNull().orEmpty()

        val sameRoutine = list.filter { it.workout.routineId == w.routineId }
        val previousWorkouts = sameRoutine.ifEmpty { if (isFromRoutine(w)) emptyList() else list }

        // The repository keeps only the exercises with this exerciseDC, sorted by position
        val occurrence = exercises.value
            .filter { it.exerciseDC.id == idExerciseDC }
            .indexOfFirst { it.exercise.id == eWs.exercise.id }
            .coerceAtLeast(0)

        // A workout without this occurrence ends the history, as it breaks the run of sessions
        return previousWorkouts.asSequence()
            .map { previousWorkout ->
                previousWorkout.exercisesWithSets
                    .filter { it.exerciseDC.id == idExerciseDC }
                    .getOrNull(occurrence)
            }
            .takeWhile { it != null }
            .filterNotNull()
            .take(limit)
            .toList()
    }

    private val _deloadSuggestions = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * The ids of the exercises the user is offered to deload, refer to [Deload]. An exercise leaves
     * it once deloaded, refer to [deloadExercise], or skipped, refer to [skipDeload].
     */
    val deloadSuggestions = _deloadSuggestions.asStateFlow()

    /**
     * Looks for the exercises that are stalled, refer to [Deload.isStalled]. An exercise whose sets
     * are already planned below the stalled load, e.g. a resumed workout that was deloaded before,
     * or that sits at the bottom of its rep range without a load, is not offered again.
     */
    private suspend fun findStalledExercises() {
        val w = workout.value
        val stalled = exercises.value.filter { eWs ->
            val mode = eWs.exercise.setMode
            if (mode == SetMode.DURATION) return@filter false

            val tracksLoad = mode == SetMode.LOAD || mode == SetMode.BODYWEIGHT_WITH_LOAD
            val range = eWs.exercise.repRange
            if (!tracksLoad && !range.isActive) return@filter false

            val sessions = previousSessionsOf(eWs, w, limit = Deload.STALLED_SESSIONS)
                .filter { it.exercise.setMode == mode }
                .map { it.sets }
            if (!Deload.isStalled(sessions, tracksLoad)) return@filter false

            val plannedSets = eWs.sets.filter { !it.completed }
            if (plannedSets.isEmpty()) return@filter false
            if (tracksLoad) {
                plannedSets.maxOf { it.load } >= Deload.sessionLoad(sessions.first())
            } else {
                plannedSets.any { it.reps != range.min }
            }
        }.map { it.exercise.id }.toSet()

        _deloadSuggestions.update { stalled }
    }

    /**
     * Deloads the sets of the exercise not trained yet: the load goes down to
     * [Deload.deloadedLoad] and, with a rep range, the repetitions go back to its bottom.
     */
    fun deloadExercise(id: Long) {
        val unitSystem = userPreferences.unitSystem.value
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id != id) return@map eWs
                val mode = eWs.exercise.setMode
                val tracksLoad = mode == SetMode.LOAD || mode == SetMode.BODYWEIGHT_WITH_LOAD
                val range = eWs.exercise.repRange
                eWs.copy(
                    sets = eWs.sets.map { set ->
                        if (set.completed) return@map set
                        var deloaded = set
                        if (tracksLoad) deloaded = deloaded.copy(load = Deload.deloadedLoad(set.load, unitSystem))
                        if (range.isActive) {
                            deloaded = deloaded.copy(
                                reps = range.min,
                                targetReps = if (set.isAmrap) range.min else set.targetReps
                            )
                        }
                        deloaded
                    }.toImmutableList()
                )
            }
        }
        _deloadSuggestions.update { it - id }
        syncToRepository()
    }

    /** Hides the deload offer of the exercise for this workout */
    fun skipDeload(id: Long) {
        _deloadSuggestions.update { it - id }
    }

    private suspend fun previousPerformancesOf(
        list: List<UiExerciseWithSets>,
        w: UiWorkout
    ): List<List<PreviousPerformanceSet>> =
        list.map { eWs ->
            val previousEWS = previousSessionOf(eWs, w)

            val repPlan = RepProgression.nextPlan(eWs.exercise.repRange, previousEWS?.sets.orEmpty())
            // The load goes up only when the whole previous session of this exercise went well,
            // and with a rep range only once its top has been completed
            val previousSessionSuccessful = repPlan?.raiseLoad
                ?: WeightProgression.isSessionSuccessful(previousEWS?.sets.orEmpty())
            val incrementMultiplier =
                WeightProgression.incrementMultiplier(previousEWS?.sets.orEmpty())
            List(eWs.sets.size) { index ->
                val previousSet = previousEWS?.sets?.getOrNull(index)
                val reps = previousSet?.reps ?: 0
                val load = previousSet?.load ?: Weight.zero()
                val time = previousSet?.elapsedTime ?: 0
                val isAmrap = previousSet?.isAmrap ?: false
                val targetReps = previousSet?.targetReps ?: 0
                val suggestedLoad = previousSet?.let {
                    WeightProgression.suggestedLoad(
                        previousLoad = load,
                        increment = eWs.exercise.weightIncrement,
                        sessionSuccessful = previousSessionSuccessful,
                        incrementMultiplier = incrementMultiplier,
                        decreasing = eWs.exercise.setMode == SetMode.ASSISTED_BODYWEIGHT
                    )
                }

                when (eWs.exercise.setMode) {
                    SetMode.LOAD -> PreviousPerformanceSet(
                        load = load,
                        reps = reps,
                        suggestedLoad = suggestedLoad,
                        isAmrap = isAmrap,
                        targetReps = targetReps
                    )

                    SetMode.BODYWEIGHT -> PreviousPerformanceSet(
                        reps = reps,
                        isAmrap = isAmrap,
                        targetReps = targetReps
                    )
                    SetMode.BODYWEIGHT_WITH_LOAD, SetMode.ASSISTED_BODYWEIGHT -> PreviousPerformanceSet(
                        load = load,
                        reps = reps,
                        suggestedLoad = suggestedLoad,
                        isAmrap = isAmrap,
                        targetReps = targetReps
                    )

                    SetMode.DURATION -> PreviousPerformanceSet(time = time)
                }.copy(
                    failed = previousSet?.failed == true,
                    suggestedReps = repPlan?.reps?.takeIf {
                        previousSet != null && eWs.exercise.setMode != SetMode.DURATION
                    }
                )

            }
        }

    fun applyPreviousSetPerformance(setId: Long) {
        exercises.value.forEachIndexed { index, eWs ->
            val setToUpdateIndex =
                eWs.sets.indexOfFirst { it.id == setId }

            val previousPerformanceSet =
                previousPerformances.value.getOrNull(index)?.getOrNull(setToUpdateIndex)

            previousPerformanceSet?.let { values ->
                val (_, load, time) = values
                val set = eWs.sets[setToUpdateIndex]
                // An AMRAP set is planned for its target, not for what was reached by going to the
                // limit. A target already planned for the set wins over the previous one
                // A rep range decides the repetitions on its own, refer to RepProgression
                val reps = values.suggestedReps
                    ?: if (set.isAmrap && set.targetReps > 0) set.targetReps else values.repsToApply
                // When the previous session was fully completed, apply the progressed load instead
                val loadToApply = values.suggestedLoad ?: load
                // A set that was AMRAP last time stays AMRAP, with the target it had
                if (values.isAmrap && eWs.exercise.setMode.hasLoad) {
                    if (!set.isAmrap) updateSetIsAmrap(true, setId)
                    if (values.targetReps > 0 && !(set.isAmrap && set.targetReps > 0)) {
                        updateSetTargetReps(values.targetReps, setId)
                    }
                }
                // The target of an AMRAP set follows the rep range as well
                if (values.suggestedReps != null && (set.isAmrap || values.isAmrap)) {
                    updateSetTargetReps(values.suggestedReps, setId)
                }
                when (eWs.exercise.setMode) {
                    SetMode.LOAD -> {
                        updateSetLoad(loadToApply, setId)
                        updateSetReps(reps, setId)
                    }

                    SetMode.BODYWEIGHT -> {
                        updateSetReps(reps, setId)
                    }

                    SetMode.BODYWEIGHT_WITH_LOAD, SetMode.ASSISTED_BODYWEIGHT -> {
                        updateSetLoad(loadToApply, setId)
                        updateSetReps(reps, setId)
                    }

                    SetMode.DURATION -> {
                        updateSetTime(time, setId)
                    }
                }
            }
        }
    }

    /**
     * Fills the sets accepted by [shouldPrefill] with what was done in the previous session of
     * their exercise, with the load raised where that session earned it. Refer to [prefilledFrom].
     */
    private suspend fun prefillFromPreviousSessions(shouldPrefill: (UiSet) -> Boolean = { true }) {
        val w = workout.value
        val previousSessions = exercises.value.associate { eWs ->
            eWs.exercise.id to previousSessionOf(eWs, w)
        }
        _exercises.update { exercises ->
            exercises.map { eWs ->
                eWs.prefilledFrom(previousSessions[eWs.exercise.id], shouldPrefill)
            }
        }
    }

    // A Job to hold the running set's stopwatch coroutine
    private var stopwatchJob: Job? = null

    private var isLoaded = false

    private val _routineId = MutableStateFlow(0L)

    /**
     * The id of the routine this workout was started from, or `0` when it has none, e.g. an empty
     * workout. It is the routine opened by "Edit routine".
     */
    val routineId = _routineId.asStateFlow()

    init {
        viewModelScope.launch {
            if (workoutId != 0L) {
                val workoutWithExercisesAndSets =
                    workoutRepository.getWorkoutWithExercisesAndSets(workoutId)

                _workout.update {
                    workoutWithExercisesAndSets.workout
                }

                // Delete previous running workout from db as it will be resaved later (see down below)
                if (workoutWithExercisesAndSets.workout.state == WorkoutState.RUNNING) {
                    workoutRepository.deleteWorkout(workoutWithExercisesAndSets.workout.toEntity())
                    workoutServiceManager.setInitialTimeElapsed(workoutWithExercisesAndSets.workout.timeElapsed)
                }

                _exercises.update {
                    workoutWithExercisesAndSets.exercisesWithSets
                }

                // A fresh workout starts from the previous session, with the progressed loads. A
                // resumed one already holds whatever the user settled on, so it is left as it is
                if (workoutWithExercisesAndSets.workout.state != WorkoutState.RUNNING) {
                    prefillFromPreviousSessions()
                }

                _idsOfSetsWithStopwatchNotStartedAtLeastOnce.update {
                    exercises.value.flatMap { it.sets }.map { it.id }.toSet()
                }

                findStalledExercises()

                isLoaded = true

                followRoutineEdits()
            }
        }

        viewModelScope.launch {
            idSetWithRunningStopwatch.collect { runningSetId ->
                // Whenever the ID changes, cancel any existing timer.
                stopwatchJob?.cancel()

                // If the new ID is a valid set ID, start a new timer.
                if (runningSetId != null) {
                    exercises.value.flatMap { it.sets }.find { it.id == runningSetId }?.let {
                        // Launch a new coroutine for the timer and assign it to the Job.
                        stopwatchJob = launch { startSetStopwatch(it) }
                    }
                }
            }
        }

        // Keep updated the exerciseDCs based on user changes
        viewModelScope.launch {
            datasetRepository.customExercises
                .distinctUntilChanged()
                .collect { customExercises ->
                    _exercises.update { exercises ->
                        exercises.mapNotNull { exercise ->
                            if (exercise.exerciseDC.isCustomExercise) {
                                // Fetch updated exerciseDC from DB. If it's deleted, delete also the associated exercises (by returning null in a mapNotNull)
                                customExercises.find { it.id == exercise.exerciseDC.id }?.let {
                                    exercise.copy(exerciseDC = it.toUi())
                                }
                            } else {
                                exercise
                            }
                        }
                    }
                }
        }
    }

    /**
     * Keeps the workout in step with its routine: whenever the routine is saved while the workout
     * is going on, i.e. it has been edited from this screen, the edits are carried into the workout.
     * Refer to [withRoutineEdits].
     */
    private suspend fun followRoutineEdits() {
        val routineId = workoutRepository.getRoutineFromRoutineID(workout.value.routineId).id
        if (routineId == 0L) return
        _routineId.update { routineId }

        var routine = workoutRepository.getWorkoutWithExercisesAndSets(routineId)

        workoutRepository.observeWorkoutWithExercisesAndSets(routineId)
            .distinctUntilChanged()
            .collect { edited ->
                if (edited == null || edited == routine) return@collect

                val idsOfSetsBefore = exercises.value.flatMap { it.sets }.map { it.id }.toSet()

                _exercises.update { exercises ->
                    exercises.withRoutineEdits(
                        before = routine.exercisesWithSets,
                        after = edited.exercisesWithSets
                    )
                }
                _workout.update {
                    it.copy(
                        title = if (edited.workout.title != routine.workout.title) edited.workout.title else it.title,
                        notes = if (edited.workout.notes != routine.workout.notes) edited.workout.notes else it.notes
                    )
                }
                routine = edited

                // The sets that came with the edit start from the previous session too
                val newSetIds = exercises.value.flatMap { it.sets }.map { it.id }.toSet() - idsOfSetsBefore
                if (newSetIds.isNotEmpty()) {
                    prefillFromPreviousSessions { it.id in newSetIds }
                    _idsOfSetsWithStopwatchNotStartedAtLeastOnce.update { it + newSetIds }
                }

                syncToRepository()
            }
    }

    fun addExerciseWithSets(exerciseDC: ExerciseDC) {
        val newExercise = UiExerciseWithSets(
            exercise = UiExercise(
                idExerciseDC = exerciseDC.id,
                setMode = when (exerciseDC.category) {
                    Category.STRETCHING, Category.CARDIO -> SetMode.DURATION
                    else -> if (exerciseDC.name.contains("Assisted", true)) {
                        SetMode.ASSISTED_BODYWEIGHT
                    } else when (exerciseDC.equipment) {
                        Equipment.BODY_ONLY, Equipment.FOAM_ROLL, Equipment.EXERCISE_BALL,
                        Equipment.MEDICINE_BALL, Equipment.BANDS -> SetMode.BODYWEIGHT

                        else -> if (exerciseDC.name.contains("Weighted", true))
                            SetMode.BODYWEIGHT_WITH_LOAD else SetMode.LOAD
                    }
                }
            ),
            exerciseDC = exerciseDC.toUi()
        )

        _exercises.update { exercises ->
            (exercises + newExercise).withNormalizedExercisePositions()
        }
        syncToRepository()
    }

    fun addSetToExercise(exerciseId: Long) {
        val newId = Random.nextLong()
        _exercises.update { exercises ->
            exercises.map { exercise ->
                if (exercise.exercise.id == exerciseId) {
                    val newSet = exercise.sets
                        .lastOrNull()?.copy(id = newId)
                        ?: UiSet()

                    val newSets = exercise.sets.toMutableList() + newSet
                    exercise.copy(sets = newSets.toImmutableList())
                } else exercise
            }
        }

        _idsOfSetsWithStopwatchNotStartedAtLeastOnce.update {
            it + newId
        }
        syncToRepository()
    }

    fun updateSetTime(time: Int, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) it.copy(
                                elapsedTime = time.coerceAtMost(60 * 100) // max = 99:59
                            ) else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }
        syncToRepository()
    }

    fun updateSetReps(reps: Int, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) it.copy(reps = reps) else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }
        syncToRepository()
    }

    /**
     * Flags the set as an AMRAP one, or clears the flag. Refer to [org.librefit.db.entity.Set.isAmrap].
     *
     * Turning the flag on seeds the target from the planned repetitions, refer to
     * [org.librefit.ui.models.withAmrap].
     */
    fun updateSetIsAmrap(isAmrap: Boolean, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) it.withAmrap(isAmrap) else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }
        syncToRepository()
    }

    /**
     * Sets the amount of repetitions an AMRAP set is planned for, i.e. the baseline the performed
     * repetitions are compared against. Refer to [org.librefit.db.entity.Set.targetReps].
     */
    fun updateSetTargetReps(targetReps: Int, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) {
                                it.copy(targetReps = targetReps.coerceAtLeast(0))
                            } else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }
        syncToRepository()
    }

    fun updateSetLoad(load: Weight, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) it.copy(load = load) else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }
        syncToRepository()
    }

    private val _nextInSuperset = MutableStateFlow<NextInSuperset?>(null)

    /**
     * The exercise to move on to after a set of a superset has been completed in the middle of its
     * round, when no rest is taken. It is cleared by the next set completed. Refer to
     * [nextInSupersetRound]
     */
    val nextInSuperset = _nextInSuperset.asStateFlow()

    fun updateSetCompleted(completed: Boolean, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) it.copy(completed = completed) else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }
        // Within a superset, the rest only comes once its round is done, refer to
        // restTimeAfterCompleting
        val restTime = if (completed) exercises.value.restTimeAfterCompleting(id) else 0
        if (restTime != 0) {
            startRestTimer(restTime, startedBySetId = id)
        }
        _nextInSuperset.update { if (completed) exercises.value.nextInSupersetRound(id) else null }
        syncToRepository()
    }

    /**
     * The id of the set whose completion started the running rest timer, so that failing it, or
     * taking the failure back, lengthens or shortens that rest instead of starting another one
     */
    private var restStartedBySetId: Long? = null

    private val isRestTimerRunning get() = restTime.value > 0

    /**
     * Marks a set as performed but short of the planned repetitions. A missed set is implicitly
     * completed, since the user did train it, but it stops the load of this exercise from being
     * increased in the next session. Refer to [org.librefit.util.WeightProgression].
     */
    fun updateSetFailed(failed: Boolean, id: Long) {
        val set = exercises.value.flatMap { it.sets }.find { it.id == id } ?: return
        if (set.failed == failed) return

        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) {
                                it.copy(failed = failed, completed = if (failed) true else it.completed)
                            } else it
                        }.toImmutableList()
                    )
                } else exercise
            }
        }

        // A failed set calls for a longer rest, refer to restTimeAfterFailing
        val restStartedByThisSet = isRestTimerRunning && restStartedBySetId == id
        when {
            // The set was already completed and its rest is running: that rest is lengthened,
            // or shortened back when the failure is taken back
            restStartedByThisSet -> {
                val delta = if (failed) FAILED_SET_EXTRA_REST else -FAILED_SET_EXTRA_REST
                // Keeps the rest bar in proportion with the new length
                initialRestTime = (initialRestTime + delta).coerceAtLeast(1)
                workoutServiceManager.addToRestTime(delta)
            }

            // Failing a set straight away completes it, so it starts its rest like completing does
            failed && !set.completed -> {
                val restTime = exercises.value.restTimeAfterFailing(id)
                if (restTime != 0) {
                    startRestTimer(restTime, startedBySetId = id)
                }
                _nextInSuperset.update { exercises.value.nextInSupersetRound(id) }
            }
        }

        syncToRepository()
    }
    fun deleteSet(id: Long) {
        // If there's the match, then the set has a running stopwatch and it has to be stopped by assigning null
        if (idSetWithRunningStopwatch.value == id) {
            _idSetWithRunningStopwatch.update { null }
        }

        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.filter { it.id != id }.toImmutableList()
                    )
                } else exercise
            }
        }
        syncToRepository()
    }

    fun updateExerciseNotes(notes: String, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id == id) eWs.copy(exercise = eWs.exercise.copy(notes = notes)) else eWs
            }
        }
        syncToRepository()
    }

    fun updateExerciseRestTime(restTime: Int, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id == id) eWs.copy(exercise = eWs.exercise.copy(restTime = restTime)) else eWs
            }
        }
        syncToRepository()
    }

    /**
     * Updates [org.librefit.ui.models.UiExercise.weightIncrement], i.e. how much heavier the
     * suggestion for the next session gets once every set of the exercise is completed without
     * being marked as missed. Refer to [org.librefit.util.WeightProgression].
     */
    fun updateExerciseWeightIncrement(weightIncrement: Weight, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id == id) eWs.copy(exercise = eWs.exercise.copy(weightIncrement = weightIncrement)) else eWs
            }
        }
        syncToRepository()
    }

    /**
     * Updates [org.librefit.ui.models.UiExercise.repRange], i.e. the repetitions the exercise climbs
     * through before the load goes up. Refer to [org.librefit.util.RepProgression].
     */
    fun updateExerciseRepRange(repRange: RepRange, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id == id) eWs.copy(exercise = eWs.exercise.copy(repRange = repRange)) else eWs
            }
        }
        syncToRepository()
    }

    fun updateExerciseSetMode(setMode: SetMode, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id == id) eWs.copy(exercise = eWs.exercise.copy(setMode = setMode)) else eWs
            }
        }
        syncToRepository()
    }

    fun updateExerciseSupersetGroup(groupId: Long?, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { eWs ->
                if (eWs.exercise.id == id) {
                    val newGroup = if (groupId != null) null else {
                        val previousWithGroup = currentExercises
                            .filter { it.exercise.id != id }
                            .lastOrNull { it.exercise.supersetGroupId != null }
                            ?.exercise?.supersetGroupId
                        previousWithGroup ?: Random.nextLong()
                    }
                    eWs.copy(exercise = eWs.exercise.copy(supersetGroupId = newGroup))
                } else if (groupId != null && eWs.exercise.supersetGroupId == groupId && eWs.exercise.id != id) {
                    eWs.copy(exercise = eWs.exercise.copy(supersetGroupId = groupId))
                } else eWs
            }
        }
        syncToRepository()
    }

    fun deleteExercise(exerciseId: Long) {
        val exerciseWithSets = exercises.value.find { it.exercise.id == exerciseId }!!
        // If there's the match, then the set has a running stopwatch and it has to be stopped by assign 0
        if (exerciseWithSets.sets.any { it.id == idSetWithRunningStopwatch.value }) {
            _idSetWithRunningStopwatch.update { 0L }
        }
        _exercises.update { currentExercises ->
            currentExercises
                .filter { it.exercise.id != exerciseId }
                .withNormalizedExercisePositions()
        }
        syncToRepository()
    }

    fun moveExercise(fromIndex: Int, toIndex: Int) {
        _exercises.update { currentExercises ->
            currentExercises.moveExercise(fromIndex = fromIndex, toIndex = toIndex)
        }
        syncToRepository()
    }

    val workoutProgress: StateFlow<Pair<Int, Int>> = exercises
        .map { list ->
            val totalSets = list.sumOf { it.sets.size }

            val completedSets = list.sumOf { it.sets.count { s -> s.completed } }

            completedSets to totalSets
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0 to 0
        )


    val timeElapsed = WorkoutService.timeElapsed
    val isStopwatchPaused = WorkoutService.isStopwatchPaused
    val restTime = WorkoutService.restTime


    private var initialRestTime = 1
    private var isFocused = true


    init {
        workoutServiceManager.startStopwatch()
        observeChanges()
        observePebble()
    }


    private fun observeChanges() {
        viewModelScope.launch(mainDispatcher) {
            WorkoutService.restTime.collect { newRestTime ->
                // The alert sound is played by WorkoutService, so that it plays with the screen off
                if (initialRestTime != 1 && newRestTime == 0) {
                    initialRestTime = 1
                }
            }
        }
    }

    /**
     * Keeps the Pebble watchapp in step with the workout, refer to [PebbleSync]: it shows the set
     * being trained and the rest timer, and the commands of its buttons are applied here as the
     * same action would be done on the screen.
     *
     * Nothing is sent while the user did not turn the watchapp on in the settings.
     */
    private fun observePebble() {
        pebbleSync.setCommandListener(::applyPebbleCommand)

        viewModelScope.launch(mainDispatcher) {
            // The rest ticks every second, but the watch counts it down on its own and is only sent
            // the rest when it starts, ends or changes length, refer to needsSending
            combine(exercises, restTime, userPreferences.pebbleSyncOn) { exercises, rest, isOn ->
                Triple(exercises, rest, isOn)
            }.collect { (exercises, rest, isOn) ->
                pebbleSync.setEnabled(isOn)

                // The workout is brought up on the watch by itself, as long as there is something
                // to show on it
                if (isOn && !isWatchAppOpened && exercises.isNotEmpty()) {
                    isWatchAppOpened = true
                    pebbleSync.openWatchApp()
                }

                pebbleSync.publish(
                    exercises.pebbleStatus(
                        unitSystem = userPreferences.unitSystem.value,
                        restSeconds = rest,
                        restTotal = initialRestTime
                    )
                )
            }
        }
    }

    /** Whether the watchapp has been brought up on the watch for this workout already */
    private var isWatchAppOpened = false

    /**
     * Applies a command the watch sent, which is the same as the action of the screen: completing
     * or taking back a set, which restarts or stops its rest as usual, and changing the rest timer.
     */
    private fun applyPebbleCommand(command: PebbleCommand) {
        when (command) {
            PebbleCommand.COMPLETE_SET ->
                exercises.value.currentSet()?.let { updateSetCompleted(true, it.set.id) }

            PebbleCommand.UNDO_SET ->
                exercises.value.lastCompletedSetId()?.let { updateSetCompleted(false, it) }

            PebbleCommand.REST_PLUS_TEN_SECONDS -> modifyRestTime(addTenSeconds = true)
            PebbleCommand.REST_MINUS_TEN_SECONDS -> modifyRestTime(addTenSeconds = false)

            PebbleCommand.END_REST -> {
                val rest = restTime.value
                if (rest > 0) workoutServiceManager.addToRestTime(-rest)
            }
        }
    }

    override fun onCleared() {
        // The watch is told that the workout is over, and a command arriving afterwards is dropped
        if (userPreferences.pebbleSyncOn.value) {
            pebbleSync.clear()
        }
        pebbleSync.setCommandListener(null)
        super.onCleared()
    }

    fun toggleStopwatch() {
        if (isStopwatchPaused.value) {
            workoutServiceManager.startStopwatch()
        } else {
            workoutServiceManager.pauseStopwatch()
        }
    }

    /**
     * It ensures that [WorkoutService] sends an alert notification only when the app is not focused
     * so only when [isFocused] is `false`
     */
    fun updateFocus(isFocused: Boolean) {
        this.isFocused = isFocused
        workoutServiceManager.updateFocus(isFocused)
        // Other screens opened on top of this one, like the routine editor, use the pending
        // workout of the repository too, so it is handed back to this workout on return
        if (isFocused && isLoaded) {
            syncToRepository()
        }
    }


    fun startRestTimer(initialValue: Int, startedBySetId: Long? = null) {
        initialRestTime = initialValue
        restStartedBySetId = startedBySetId
        workoutServiceManager.startRestTimer(initialValue)
    }

    fun modifyRestTime(addTenSeconds: Boolean) {
        workoutServiceManager.modifyRestTime(addTenSeconds)
    }

    val restTimerProgress = restTime
        .map { it.toFloat() / initialRestTime }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0f
        )

    fun stopWorkoutService() {
        workoutServiceManager.stopService()
    }


    val keepScreenOn = userPreferences.workoutScreenOn


    /**
     * Auto-syncs UI changes to the repository. This guarantees the repository is the
     * single source of truth for all uncommitted workout state.
     */
    private fun syncToRepository() {
        viewModelScope.launch(ioDispatcher) {
            workoutRepository.setPendingWorkout(
                UiWorkoutWithExercisesAndSets(
                    workout = workout.value.copy(
                        state = WorkoutState.RUNNING,
                        timeElapsed = timeElapsed.value
                    ),
                    exercisesWithSets = exercises.value.withNormalizedExercisePositions()
                        .toImmutableList()
                )
            )
        }
    }

    // Safety-net persistence: writes to DB every 2s if state is pending.
    // Separate this from UI-driven sync to avoid the heartbeat being reset by frequent timer ticks.
    init {
        viewModelScope.launch(ioDispatcher) {
            // Observe workout and exercises only, ignoring timeElapsed to avoid frequent resets
            combine(workout, exercises) { w, e -> w to e }
                .debounce(2000.milliseconds)
                .collect { (w, e) ->
                    // Do not save when user navigates away
                    if (isFocused) {
                        saveRunningWorkout(Triple(w, e, timeElapsed.value))
                    }
                }
        }
    }

    private val _runningWorkoutId = MutableStateFlow(0L)
    val runningWorkoutId = _runningWorkoutId.asStateFlow()
    suspend fun saveRunningWorkout(state: Triple<UiWorkout, List<UiExerciseWithSets>, Int>) {
        val (w, e, t) = state
        _runningWorkoutId.update { id ->
            workoutRepository.addWorkoutWithExercisesAndSets(
                WorkoutWithExercisesAndSets(
                    workout = w.copy(
                        id = id,
                        state = WorkoutState.RUNNING,
                        timeElapsed = t
                    ).toEntity(),
                    exercisesWithSets = e
                        .withNormalizedExercisePositions()
                        .map { it.toEntity() },
                )
            )
        }
    }


    val isHeaderSticky = userPreferences.isWorkoutHeaderSticky

    val useScrollWheelForInput = userPreferences.useScrollWheelForInput

    val dismissScrollWheelInputAutomatically = userPreferences.dismissScrollWheelInputAutomatically

    val displayExercisesImages = userPreferences.showExercisesImages

    val defaultBarWeight = userPreferences.defaultBarWeight

    fun saveDefaultBarWeight(value: Double) {
        viewModelScope.launch {
            userPreferences.saveDefaultBarWeight(value)
        }
    }
}
