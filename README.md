CookMate

ФИО: Басов Иван Алексеевич  
Группа: Б9123-09.03.03пикд

## ДЗ №6: Flow поверх проекта ДЗ №4/5

Проект сохраняет стек прошлых работ: Compose only, Hilt, Retrofit, Room, Navigation Compose, Repository, ViewModel, coroutines и `viewModelScope`.

## Реактивная логика

UI-состояние собирается не через ручной `copy` всего экрана, а из независимых потоков:

1. `searchQuery: StateFlow<String>`
   - пользовательский ввод является источником поиска;
   - поиск запускается по мере ввода, без обязательной кнопки submit;
   - применяется `debounce(350)` и `distinctUntilChanged()`.

2. `refreshRequests: SharedFlow<Unit>`
   - поток действий Retry/Refresh;
   - объединяется с текущим query и заново запускает поиск.

3. `favoritesFromRoom: Flow<List<Meal>>`
   - data-layer источник из Room;
   - избранное автоматически обновляет Search/Favorites/Detail UI.

4. `showOnlyFavoritesFlow: Flow<Boolean>`
   - data-layer источник из DataStore;
   - переключатель "Только избранное" сохраняется и сразу влияет на список.

5. `selectedMealId + mealDetailState`
   - длительное состояние выбранного detail;
   - detail читает избранное из Room перед API и fallback-ится в Room при ошибке сети.

## Используемые Flow-операторы

- `combine()` - собирает query, retry, Room favorites, DataStore-настройку, selected detail и detail-state в один `CookMateUiState`.
- `debounce(350)` - не отправляет API-запрос на каждый символ.
- `distinctUntilChanged()` - не повторяет одинаковый поиск.
- `flatMapLatest()` - отменяет устаревший API-запрос при новом query.
- `map()` - преобразует API-результат в `MealUiState`.
- `onStart()` - выдаёт `Loading` перед сетевым запросом и стартовый retry-сигнал.
- `catch()` - переводит ошибки поиска в `Error + Retry`.
- `stateIn()` - держит актуальное состояние для UI.

## Почему Flow используется по назначению

- Экран списка зависит одновременно от ввода, retry-событий, Room, DataStore и результата API.
- `allMeals` больше не мутируется побочным эффектом внутри flow-цепочки: список выводится из текущего search-result, избранного и detail.
- SharedFlow не используется как snackbar/navigation event bus; он моделирует поток пользовательских refresh/retry действий.
- Search и Detail экраны получают состояние и callbacks, а не работают напрямую с ViewModel.

## Используемый API

TheMealDB: https://www.themealdb.com/api.php

- `GET /search.php?s={name}` - поиск рецептов
- `GET /lookup.php?i={id}` - детали рецепта

## Что хранится в Room

Таблица: `favourite_meals`

Сценарий: Favourites. Избранные рецепты сохраняются в Room, переживают перезапуск и автоматически влияют на UI через Room Flow.

## Как проверить

1. Начать вводить название рецепта, например `chicken`.
2. Дождаться автоматического поиска после паузы ввода.
3. Добавить рецепт в избранное.
4. Включить "Только избранное" - список сразу отфильтруется.
5. Перезапустить приложение - избранное и настройка фильтра останутся.
6. Открыть detail избранного без интернета - данные берутся из Room.

## Скриншоты

1. `Скрины/list.jpg` - список/поиск.
2. `Скрины/loading.jpg` - загрузка.
3. `Скрины/error.jpg` - ошибка с Retry.
4. `Скрины/detail.jpg` - detail рецепта.
5. `Скрины/favorites.jpg` - избранное после перезапуска.
6. `Скрины/database.jpg` - таблица Room `favourite_meals`.




