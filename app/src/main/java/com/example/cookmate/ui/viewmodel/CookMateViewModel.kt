package com.example.cookmate.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cookmate.data.model.Meal
import com.example.cookmate.data.repository.MealRepository
import com.example.cookmate.data.service.FavouriteMealService
import com.example.cookmate.ui.state.CookMateUiState
import com.example.cookmate.ui.state.MealDetailUiState
import com.example.cookmate.ui.state.MealUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CookMateViewModel @Inject constructor(
    private val repository: MealRepository,
    private val favouriteService: FavouriteMealService
) : ViewModel() {

    private val _searchQuery = MutableSharedFlow<String>(replay = 0, extraBufferCapacity = 1)
    private val _lastSearchQuery = MutableStateFlow<String>("")

    private val favoritesFromRoom = favouriteService.getAllFavourites()
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    private val _allMeals = MutableStateFlow<List<Meal>>(emptyList())

    private val _selectedMealId = MutableStateFlow<String?>(null)

    private val _mealDetailState = MutableStateFlow<MealDetailUiState>(MealDetailUiState.Loading)

    private val searchResults: Flow<MealUiState> = _searchQuery
        .flatMapLatest { query ->
            if (query.isBlank()) {
                flowOf(MealUiState.Empty)
            } else {
                repository.searchMealsByNameFlow(query)
                    .map { meals ->
                        _allMeals.value = (_allMeals.value + meals).distinctBy { it.idMeal }
                        if (meals.isEmpty()) MealUiState.Empty else MealUiState.Success(meals)
                    }
                    .onStart { emit(MealUiState.Loading) }
            }
        }
        .onStart { emit(MealUiState.Empty) }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(MealUiState.Error("Ошибка поиска: ${e.localizedMessage ?: "Проверьте интернет"}"))
        }

    val uiState: Flow<CookMateUiState> = combine(
        searchResults,
        _lastSearchQuery,
        favoritesFromRoom
    ) { searchState, searchQuery, favorites ->
        UiInputs(searchState, searchQuery, favorites)
    }.combine(_selectedMealId) { inputs, selectedId ->
        val favoriteIds = inputs.favorites.map { it.idMeal }

        val filteredMeals = inputs.searchState

        CookMateUiState(
            searchQuery = inputs.searchQuery,
            mealListState = filteredMeals,
            allMeals = _allMeals.value,
            favoriteMeals = inputs.favorites,
            favorites = favoriteIds,
            selectedMealId = selectedId ?: "",
            mealDetailState = if (selectedId == null) null else _mealDetailState.value
        )
    }.combine(_mealDetailState) { state, detailState ->
        if (state.selectedMealId == null) {
            state.copy(mealDetailState = null)
        } else {
            state.copy(mealDetailState = detailState)
        }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5000), CookMateUiState())

    private data class UiInputs(
        val searchState: MealUiState,
        val searchQuery: String,
        val favorites: List<Meal>
    )

    fun updateSearchQuery(query: String) {
        _lastSearchQuery.value = query
    }

    fun submitSearch() {
        if (!_searchQuery.tryEmit(_lastSearchQuery.value)) {
            viewModelScope.launch {
                _searchQuery.emit(_lastSearchQuery.value)
            }
        }
    }

    fun selectMealForDetail(mealId: String) {
        _selectedMealId.value = mealId
        _mealDetailState.value = MealDetailUiState.Loading
        viewModelScope.launch {
            try {
                val meal = repository.getMealDetails(mealId)
                _allMeals.value = (_allMeals.value + meal).distinctBy { it.idMeal }
                _mealDetailState.value = MealDetailUiState.Success(meal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _mealDetailState.value = MealDetailUiState.Error("Ошибка загрузки: ${e.localizedMessage ?: "Проверьте интернет"}")
            }
        }
    }

    fun toggleFavorite(mealId: String) {
        viewModelScope.launch {
            try {
                val meal = _allMeals.value.firstOrNull { it.idMeal == mealId } ?: return@launch

                val isFavorite = favouriteService.isFavourite(mealId)

                if (isFavorite) {
                    favouriteService.removeFavourite(mealId)
                } else {
                    favouriteService.addFavourite(meal)
                }
            } catch (_: Exception) {}
        }
    }

    fun toggleFavorite(meal: Meal) {
        toggleFavorite(meal.idMeal)
    }

    fun clearDetail() {
        _selectedMealId.value = null
        _mealDetailState.value = MealDetailUiState.Loading
    }
}
