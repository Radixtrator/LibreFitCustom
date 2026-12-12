/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2024-2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

package org.librefit.ui.screens.editWorkout

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.librefit.db.entity.ExerciseDC
import org.librefit.db.relations.WorkoutWithExercisesAndSets
import org.librefit.db.repository.UserPreferencesRepository
import org.librefit.db.repository.WorkoutRepository
import org.librefit.enums.SetMode
import org.librefit.enums.WorkoutState
import org.librefit.enums.exercise.Category
import org.librefit.enums.exercise.Equipment
import org.librefit.models.RoutineFile
import org.librefit.models.RepRange
import org.librefit.models.Weight
import org.librefit.nav.Route
import org.librefit.ui.models.UiExercise
import org.librefit.ui.models.UiExerciseWithSets
import org.librefit.ui.models.UiSet
import org.librefit.ui.models.UiWorkout
import org.librefit.ui.models.UiWorkoutWithExercisesAndSets
import org.librefit.ui.models.mappers.toEntity
import org.librefit.ui.models.mappers.toUi
import org.librefit.ui.models.moveExercise
import org.librefit.ui.models.withAmrap
import org.librefit.ui.models.withNormalizedExercisePositions
import java.io.IOException
import kotlin.random.Random

class EditWorkoutScreenViewModel(
    route: Route.EditWorkoutScreen,
    private val workoutRepository: WorkoutRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val userPreferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    val showExercisesImages = userPreferencesRepository.showExercisesImages
    val useScrollWheelForInput = userPreferencesRepository.useScrollWheelForInput

    val dismissScrollWheelInputAutomatically =
        userPreferencesRepository.dismissScrollWheelInputAutomatically

    val defaultBarWeight = userPreferencesRepository.defaultBarWeight

    fun saveDefaultBarWeight(value: Double) {
        viewModelScope.launch {
            userPreferencesRepository.saveDefaultBarWeight(value)
        }
    }

    private val workoutId = route.workoutId


    private val _isRoutine = MutableStateFlow(false)
    private val isRoutine = _isRoutine.asStateFlow()

    private val _workout = MutableStateFlow(UiWorkout())
    val workout = _workout.asStateFlow()

    private val _routine = MutableStateFlow(UiWorkout())
    val routine = _routine.asStateFlow()

    private val _exercises = MutableStateFlow<List<UiExerciseWithSets>>(emptyList())
    val exercises = _exercises.asStateFlow()

    init {
        viewModelScope.launch(ioDispatcher) {
            if (workoutId != 0L) {
                val workoutWithExercisesAndSets =
                    workoutRepository.getWorkoutWithExercisesAndSets(workoutId)

                val workoutInDb = workoutWithExercisesAndSets.workout

                _isRoutine.update {
                    workoutInDb.state == WorkoutState.ROUTINE
                }

                _workout.update {
                    workoutInDb.copy(state = WorkoutState.COMPLETED)
                }

                _exercises.update {
                    workoutWithExercisesAndSets.exercisesWithSets
                }
            } else {
                _isRoutine.update {
                    true
                }
            }

            _routine.update {
                if (isRoutine.value) {
                    workout.value
                } else {
                    workoutRepository.getRoutineFromRoutineID(workout.value.routineId).toUi()
                }
            }
        }
    }

    /**
     * Auto-syncs UI changes to the repository. This guarantees the repository is always the 
     * single source of truth, avoiding race conditions during screen transitions.
     */
    private fun syncToRepository() {
        val state = if (isRoutine.value) WorkoutState.ROUTINE else WorkoutState.COMPLETED
        val workoutWithExercises = UiWorkoutWithExercisesAndSets(
            workout = workout.value.copy(state = state),
            exercisesWithSets = exercises.value.withNormalizedExercisePositions().toImmutableList()
        )
        viewModelScope.launch(ioDispatcher) {
            workoutRepository.setPendingWorkout(workoutWithExercises)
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
        _exercises.update { exercises ->
            exercises.map { exercise ->
                if (exercise.exercise.id == exerciseId) {
                    val newSet = exercise.sets
                        .lastOrNull()?.copy(id = Random.nextLong())
                        ?: UiSet()

                    val newSets = exercise.sets.toMutableList() + newSet
                    exercise.copy(sets = newSets.toImmutableList())
                } else exercise
            }
        }
        syncToRepository()
    }

    fun updateSetTime(time: Int, id: Long) {
        _exercises.update { currentExercises ->
            currentExercises.map { exercise ->
                if (exercise.sets.any { it.id == id }) {
                    exercise.copy(
                        sets = exercise.sets.map {
                            if (it.id == id) it.copy(elapsedTime = time) else it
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
        syncToRepository()
    }

    /**
     * Marks a set as performed but short of the planned repetitions. A missed set is implicitly
     * completed, since the user did train it, but it stops the load of this exercise from being
     * increased in the next session. Refer to [org.librefit.util.WeightProgression].
     */
    fun updateSetFailed(failed: Boolean, id: Long) {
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
        syncToRepository()
    }
    fun deleteSet(id: Long) {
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


    fun updateTitle(string: String) {
        _workout.update { it.copy(title = string) }
        syncToRepository()
    }

    fun updateNotes(string: String) {
        _workout.update { it.copy(notes = string) }
        syncToRepository()
    }

    /**
     * Fills the routine being created with the one exported to [uri], refer to [RoutineFile]. Its
     * exercises are added after the ones already there, and its title and notes are only taken
     * where nothing has been typed yet. Nothing is stored until the routine is saved.
     *
     * [onFailure] is invoked when [uri] cannot be read as a routine file.
     */
    fun importRoutine(contentResolver: ContentResolver, uri: Uri, onFailure: () -> Unit) {
        viewModelScope.launch {
            val payload = try {
                withContext(ioDispatcher) {
                    val text = contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: throw IOException("Cannot open $uri")

                    Json { ignoreUnknownKeys = true }.decodeFromString(RoutineFile.serializer(), text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onFailure()
                return@launch
            }

            // Fresh ids, as the ones of the file belong to the database the routine was exported
            // from. The sets are a plan, so nothing is marked as done
            val importedExercises = payload.exercisesWithSets.map { exerciseWithSets ->
                val ui = exerciseWithSets.toUi()
                ui.copy(
                    exercise = ui.exercise.copy(id = Random.nextLong(), workoutId = 0),
                    sets = ui.sets.map { set ->
                        set.copy(id = Random.nextLong(), exerciseId = 0, completed = false, failed = false)
                    }.toImmutableList()
                )
            }

            _workout.update { workout ->
                workout.copy(
                    title = workout.title.ifBlank { payload.workout.title },
                    notes = workout.notes.ifBlank { payload.workout.notes }
                )
            }
            _exercises.update { exercises ->
                (exercises + importedExercises).withNormalizedExercisePositions()
            }
            syncToRepository()
        }
    }

    fun isTitleEmpty(): Boolean {
        return workout.value.title.isEmpty()
    }

    fun isTitleTooLong(): Boolean {
        return workout.value.title.length >= 30
    }


    fun saveWorkoutWithExercisesInDB() {
        val state = if (isRoutine.value) WorkoutState.ROUTINE else WorkoutState.COMPLETED
        val workoutWithExercisesAndSets = WorkoutWithExercisesAndSets(
            workout = workout.value.copy(state = state).toEntity(),
            exercisesWithSets = exercises.value
                .withNormalizedExercisePositions()
                .map { it.toEntity() }
        )

        viewModelScope.launch(ioDispatcher) {
            // The screen leaves right after saving, which clears this ViewModel, so the save must
            // not be cut short halfway
            withContext(NonCancellable) {
                workoutRepository.addWorkoutWithExercisesAndSets(workoutWithExercisesAndSets)
            }
        }
    }


    /**
     * Returns `null` when a new routine is created, `true` when a routine is edited and `false` when
     * a past workout is edited
     */
    fun getTypeOfEdit(): Boolean? {
        return if (workout.value.id == 0L) null else isRoutine.value
    }
}
