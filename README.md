CookMate

ФИО: Басов Иван Алексеевич  
Группа: Б9123-09.03.03пикд

ДЗ №5: Flow-based Reactive Architecture

Реактивная архитектура построена на 5+ независимых источниках данных:

1. Search Query (SharedFlow) - с debounce(300ms) + distinctUntilChanged
	- Пользовательский ввод преобразуется в поток
	- flatMapLatest отменяет старый запрос при новом query

2. Category Filter (StateFlow) - фильтр категории
	- combine переоценивает результаты при смене фильтра

3. Show Only Favorites (StateFlow из DataStore) - сохраняемое пользовательское предпочтение
	- Автоматически фильтрует результаты поиска в реальном времени

4. Favorites (StateFlow из Room) - все избранные рецепты
	- Синхронизировано с БД, обновляется при добавлении/удалении

5. API Results (Repository Flow) - результаты поиска рецептов
	- flatMapLatest вызывает searchMealsByNameFlow(query)

Используемые операторы Flow:
- debounce(300) - отсрочка запроса при печати пользователя
- distinctUntilChanged() - исключить повторяющиеся запросы
- flatMapLatest() - отменить предыдущий API запрос
- combine() - объединить все 5 источников в одно UI состояние
- stateIn() - преобразовать в StateFlow
- map(), catch() - трансформирование данных

Ключевые компоненты:
- PreferencesManager - управление preferences через DataStore
- CookMateViewModel - реактивная логика с combine/flatMapLatest
- MealRepository - Flow методы для API запросов

---

Используемые API:
1. TheMealDB: https://www.themealdb.com/api.php
	- GET /search.php?s={name}
	- GET /lookup.php?i={id}

Что хранится в Room:
1. favourite_meals
	- Добавленные в избранное рецепты сохраняются в БД
	- После перезапуска приложения все рецепты, ингредиенты и картинки восстанавливаются

Как проверить:
1. Найти рецепт, открыть detail, добавить в избранное
2. Полностью закрыть приложение
3. Выключить интернет
4. Открыть приложение → Избранное → открыть detail
5. Рецепт, ингредиенты и картинка остались (данные берутся из БД)

Скриншоты:
1. Скрины/List.jpg - основной список/поиск
2. Скрины/Loading.jpg - состояние загрузки
3. Скрины/Error.jpg - состояние ошибки (без сети)
4. Скрины/Detail.jpg - экран detail рецепта
5. Скрины/Favourites.jpg - экран избранного после перезапуска
6. Скрины/Database.jpg - состояние таблицы Room (favourite_meals) в Database Inspector




