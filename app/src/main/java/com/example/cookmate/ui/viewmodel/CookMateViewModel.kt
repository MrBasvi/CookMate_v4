package com.example.cookmate.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cookmate.data.model.Meal
import com.example.cookmate.data.preferences.PreferencesManager
import com.example.cookmate.data.repository.MealRepository
import com.example.cookmate.data.service.FavouriteMealService
import com.example.cookmate.ui.state.CookMateUiState
import com.example.cookmate.ui.state.MealDetailUiState
import com.example.cookmate.ui.state.MealUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class CookMateViewModel @Inject constructor(
    private val repository: MealRepository,
    private val favouriteService: FavouriteMealService,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val favoritesFromRoom = favouriteService.getAllFavourites()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val showOnlyFavorites = preferencesManager.showOnlyFavoritesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val _selectedMealId = MutableStateFlow<String?>(null)
    private val _mealDetailState = MutableStateFlow<MealDetailUiState>(MealDetailUiState.Loading)

    private val searchResults = combine(
        _searchQuery
            .debounce(350)
            .map { it.trim() }
            .distinctUntilChanged(),
        refreshRequests.onStart { emit(Unit) }
    ) { query, _ -> query }
        .flatMapLatest { query ->
            if (query.isBlank()) {
                flowOf(SearchSnapshot(MealUiState.Empty, emptyList()))
            } else {
                flow {
                    val meals = repository.searchMealsByName(query)
                    emit(
                        SearchSnapshot(
                            state = if (meals.isEmpty()) MealUiState.Empty else MealUiState.Success(meals),
                            meals = meals
                        )
                    )
                }
                    .onStart { emit(SearchSnapshot(MealUiState.Loading, emptyList())) }
            }
        }
        .catch { e ->
            if (e is CancellationException) throw e
            emit(SearchSnapshot(MealUiState.Error("Ошибка поиска: ${e.localizedMessage ?: "Проверьте интернет"}"), emptyList()))
        }

    private val listInputs = combine(
        searchResults,
        _searchQuery,
        favoritesFromRoom,
        showOnlyFavorites
    ) { searchSnapshot, searchQuery, favorites, onlyFavorites ->
        ListInputs(searchSnapshot, searchQuery, favorites, onlyFavorites)
    }

    val uiState: StateFlow<CookMateUiState> = combine(
        listInputs,
        _selectedMealId,
        _mealDetailState
    ) { inputs, selectedId, detailState ->
        val favoriteIds = inputs.favorites.map { it.idMeal }
        val hasQuery = inputs.searchQuery.isNotBlank()
        val visibleSearchState = when {
            !inputs.showOnlyFavorites -> inputs.searchSnapshot.state
            inputs.searchSnapshot.state is MealUiState.Success -> {
                val filtered = inputs.searchSnapshot.state.meals.filter { it.idMeal in favoriteIds }
                if (filtered.isEmpty()) MealUiState.Empty else MealUiState.Success(filtered)
            }
            inputs.searchSnapshot.state is MealUiState.Empty -> {
                if (hasQuery || inputs.favorites.isEmpty()) {
                    MealUiState.Empty
                } else {
                    MealUiState.Success(inputs.favorites)
                }
            }
            else -> inputs.searchSnapshot.state
        }
        val detailMeal = (detailState as? MealDetailUiState.Success)?.meal
        val allMeals = (inputs.searchSnapshot.meals + inputs.favorites + listOfNotNull(detailMeal))
            .distinctBy { it.idMeal }

        CookMateUiState(
            searchQuery = inputs.searchQuery,
            mealListState = visibleSearchState,
            allMeals = allMeals,
            favoriteMeals = inputs.favorites,
            favorites = favoriteIds,
            selectedMealId = selectedId,
            mealDetailState = if (selectedId == null) null else detailState,
            showOnlyFavorites = inputs.showOnlyFavorites
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CookMateUiState())

    private data class SearchSnapshot(
        val state: MealUiState,
        val meals: List<Meal>
    )

    private data class ListInputs(
        val searchSnapshot: SearchSnapshot,
        val searchQuery: String,
        val favorites: List<Meal>,
        val showOnlyFavorites: Boolean
    )

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun retrySearch() {
        refreshRequests.tryEmit(Unit)
    }

    fun selectMealForDetail(mealId: String) {
        _selectedMealId.value = mealId
        _mealDetailState.value = MealDetailUiState.Loading
        viewModelScope.launch {
            try {
                val favouriteMeal = favouriteService.getFavourite(mealId)
                if (favouriteMeal?.ingredients?.isNotEmpty() == true) {
                    _mealDetailState.value = MealDetailUiState.Success(favouriteMeal)
                    return@launch
                }

                val meal = repository.getMealDetails(mealId)
                _mealDetailState.value = MealDetailUiState.Success(meal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cachedMeal = favouriteService.getFavourite(mealId)
                _mealDetailState.value = if (cachedMeal != null) {
                    MealDetailUiState.Success(cachedMeal)
                } else {
                    MealDetailUiState.Error("Ошибка загрузки: ${e.localizedMessage ?: "Проверьте интернет"}")
                }
            }
        }
    }

    fun toggleFavorite(mealId: String) {
        viewModelScope.launch {
            try {
                val isFavorite = favouriteService.isFavourite(mealId)

                if (isFavorite) {
                    favouriteService.removeFavourite(mealId)
                } else {
                    val meal = uiState.value.allMeals.firstOrNull { it.idMeal == mealId }
                        ?: (uiState.value.mealDetailState as? MealDetailUiState.Success)?.meal
                        ?: repository.getMealDetails(mealId)
                    val mealWithDetails = if (meal.ingredients.isEmpty()) {
                        repository.getMealDetails(mealId)
                    } else {
                        meal
                    }
                    favouriteService.addFavourite(mealWithDetails)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _mealDetailState.value = MealDetailUiState.Error("Ошибка избранного: ${e.localizedMessage ?: "Попробуйте позже"}")
            }
        }
    }

    fun toggleFavorite(meal: Meal) {
        toggleFavorite(meal.idMeal)
    }

    fun clearDetail() {
        _selectedMealId.value = null
        _mealDetailState.value = MealDetailUiState.Loading
    }

    fun setShowOnlyFavorites(show: Boolean) {
        viewModelScope.launch {
            preferencesManager.setShowOnlyFavorites(show)
        }
    }
}
