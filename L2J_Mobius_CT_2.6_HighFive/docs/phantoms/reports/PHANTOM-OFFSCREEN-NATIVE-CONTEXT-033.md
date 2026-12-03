# PHANTOM-OFFSCREEN-NATIVE-CONTEXT-033

**BLOCKED.** На TEST33332 воспроизведена конкуренция нативного обновления после level-up за физический слот. У штатной загрузки `Player` обнаружены побочные эффекты ещё до `spawnMe`. Приватный пересчёт и его SQL-приёмка остались открыты. Рабочий Bartz оставлен на 032.

## D1. Исходное состояние и точная причина

Проверены корневой и модульный `AGENTS.md`, `README.md`, генеральный план, рабочий контракт, стандарт пакета, пакет 033 и относящиеся к задаче части отчётов 028, 030, 032. Манифест 033 совпал по размеру и SHA-256 для 8 из 8 файлов. Пакет находится внутри `L2J_Mobius_CT_2.6_HighFive/docs`. Локальный HEAD и свежий origin перед работой совпали с `013707835c8f45d855678b640658b9ae82407c96`. Источник установленного JAR `3a2bcb46c8560ea1f1e55c6fcd0367ea1a343076` входит в ancestry baseline. SHA-256 JAR `9B04ED078D9067EB7D5072E4E01F530ECBD2371963D7CAAC4EC1F96D497AEA27`.

`PhantomBackgroundSimulationPolicy.withPoints` помечает пересчёт после смены уровня. `PhantomHistoricalBackgroundService.ensureNativeContext` передаёт его в `refreshCanonicalBaseline`, где `HISTORICAL_BASELINE` занимает обычный физический слот, затем проходит дематериализацию. Воспроизведение на установленном JAR, seed `33003312`, cap `1` и отдельном владельце единственного слота. Штатный виртуальный FARM поднял профиль 13 с уровня 3 на 4. На следующем вызове `advance` тот же запрос `080962924f09037ffda3952f75c350d2f3f40c3d2ffb0da010ac947f594bb15e` получил `RETRY/catchup.recovery.materialize_capacity_reached`. Курсор `1000002`, состояние, claim и epoch владельца слота сохранились. RED с требованием продолжить FARM при занятом слоте дал ожидаемый exit 1.

В срезе Bartz после восстановления очередь содержала 64 заявки. В 15:57:40 EET накопленные счётчики дали `granted=306`, `handoverGranted=297`, `noEligibleOrReadyStore=8075`, `queueFull=55495`. В 218 завершённых исторических окнах было 57 остановок `LEVEL_UP` и 2 040 416 мс неиспользованного из-за них модельного бюджета. `noEligibleOrReadyStore` в 032 объединяет две причины. Эти счётчики и ночные паузы 84–111 минут охватывают больше веток, чем подтверждённый в TEST отказ после level-up.

## D2. Блокирующая граница нативной загрузки

До `spawnMe` на штатном пересчёте в TEST объект персонажа ещё отсутствовал в World, а 16 его предметов уже были зарегистрированы в World и `PlayerAutoSaveTaskManager.contains(player)` возвращал `true`. В фазе `beforeStore` тот же объект находился в World и каноническая строка имела `online=2`. После штатного STORE `online=0`.

`Player.restore` вызывает `Inventory.restore` и загрузку остальных контейнеров. Восстановление экипировки через `setPaperdollItem` запускает штатные listeners и записи предметов. Загрузка навыков включает `rewardSkills`, а конструктор создаёт AI и ставит vitality task. Удаление обычного `Player` использует `deleteMeNative` с обновлением `online`/`lastAccess`. Пропуск одного `spawnMe` оставил бы эти эффекты. Локальный detached-аналог `L2jPhantomBackgroundAuthority.nativeFarmTarget` работает со stock `Monster` и не загружает канонические строки игрока, предметов и выученных навыков.

Безопасная точка расширения требует явно отделить загружаемые для нативного расчёта факты игрока от публикации экипировки, skill-эффектов, задач и login/logout. Близкий аналог со стороны записи уже есть в `PhantomBackgroundService.refreshNativeVitalsLocked`, `captureOwnedNative` и связке `prepareOwnedStore`/`finalizeOwnedStore`. После проверки безопасной загрузки эти владельцы позволяют сохранить точную связь PNC с каноническим состоянием и удерживать identity до окончания STORE. Для гонки с наблюдателем подходит имеющаяся проверка committed position в `PhantomSystem.offscreenObserverAdmission`. Вызывать штатную ветку после отказа до начала записи допустимо только после освобождения точного владельца. Неизвестный исход STORE требует штатного восстановления под тем же владельцем.

## D3. Продолжение FARM и штатный spoil

После освобождения слота тот же исторический запрос прошёл штатный нативный пересчёт и продолжил FARM. Две подтверждённые выплаты дали EXP `1167 → 1587`, +20 SP и +130 Adena. Проверены канонические level/EXP/SP, `online=0` после STORE и `IDEMPOTENT` для повтора принятой операции. Отдельный существующий `028s` подтвердил spoil у NPC `20317` при выученных `42/254` rank 1. Канонические предметы получили `1786 ×20`, живой NPC остался с прежним HP. Эти результаты относятся к штатному пути 032.

## D4. Наблюдаемость

На живом 032 сняты штатные метрики очереди, остановок уровня и последние канонические квитанции. В read-only census в 15:58:26 EET были 518 `NORMAL.VICTORY`, 84 `NORMAL.VICTORY+BLUE.AVOIDED`, 44 `NORMAL.VICTORY+RED.AVOIDED`, 2 `NORMAL.VICTORY+BLUE.VICTORY` и 1 `BLUE.VICTORY`. Каждый профиль представлен своей последней квитанцией. Метрики приватной ветки и разбивка `noEligibleOrReadyStore` остались открыты.

## D5. Проверки K0–K7

| Gate | Факт |
| --- | --- |
| K0 | Манифест 8/8, baseline, свежий origin, ancestry, установленный JAR и PID сверены. Отказ cap после нужного level-up причинно подтверждён в TEST. |
| K1 | Baseline RED воспроизведён при cap 1. GREEN приватного пути `NOT_RUN`. |
| K2 | Замер внутри штатного lifecycle доказал публикацию предметов, autosave и последующий `online=2`. Отсутствие этих эффектов на приватном пути `BLOCKED`. |
| K3 | Baseline retry, последующий FARM и точный replay прошли. Spoil прошёл отдельным штатным сценарием. Цепочка с приватным пересчётом `NOT_RUN`. |
| K4 | DB-free контроли точного запроса, STORE, удержания владельца и появления человека прошли на 032. Гонка человека и приватного владельца `NOT_RUN`. |
| K5 | Штатный restart fixture сохранил первую награду. Реестр TEST после очистки пуст. Приватные STORE rollback, unknown/STOP и повтор `NOT_RUN`. |
| K6 | Финальный read-only срез действующего Bartz выполнен. Поставка и новый smoke `NOT_RUN`. |
| K7 | Русский отчёт, отдельный learned-only коммит, точная область публикации и очистка собственного scratch. |

- Компиляция JDK 25 против точной копии JAR 032. `javac -encoding UTF-8 -cp <JAR и библиотеки> -d <scratch/testbin> @<список test/java>` завершилась с кодом 0. Ранние попытки неполной компиляции test runner не разрешили зависимости исходников. Явный полный список и исключение sources JAR восстановили компиляцию.
- `PhantomTestDatabaseProvisioner` завершился с кодом 0 на loopback `33332`, 127 штатных SQL-скриптов. Использовался test-only guard с точной привязкой к 33332 внутри scratch. Первая попытка запуска runner указала неверное имя файла конфигурации, остановилась в guard с exit 2 и была повторена с `Database.test.ini`.
- `PhantomTestLauncher historical-background-goal033a 33003312`, `phantom.historical.profileIdBase=13`, фильтр `033` дал штатный ожидаемый RED, exit 1. С фильтром `033,028s` и scratch-режимом проверки baseline прошли 2/2, exit 0. Основа сценариев — существующие `testOfflineCareer028`, `testOfflineSpoil028` и контроль насыщения из `028k`. Добавленные измерения выполнялись только в scratch. `afterAll.afterManagedCleanup.owners=registry=0 retained=[]`.
- `PhantomTestLauncher activity-scheduler 20260725001` без БД. Первый запуск дал 39/40 из-за отсутствия выходного каталога одного теста в scratch. После создания каталога штатный повтор дал 40/40, exit 0. Общий `ant verify` и сборка JAR не запускались.

## D6. Bartz

`STATUS.cmd` и штатный `BartzNightCensus.java` подтвердили Bartz на `33331`, 5 000 READY и 24 INCONSISTENT. Профиль 7 остался level 13 / EXP 141 343 / SP 6 875 / HP 272 / online 0 / historical `COMPLETE`. Хеш `background.state` профиля 7 этот census не возвращает. Стартовый журнал содержит 200 offline traders и 203 Geo-региона. Файл статуса физического слоя подтвердил 128 ordinary, 32 активных и материализованных dedicated scouts, cap 160, heap 12 GiB. Режим разведчиков `ALWAYS`, legacy trainer при запуске `false`.

Действующие PID и creation UTC ticks совпали между исходной и итоговой проверками. GS `25384` / `639318939981141716`, LS `20212` / `639318939957280470`, SQL `20424` / `639318939785010916`. Bartz работает на проверенном 032. Из-за открытого D2 `STOPGS`/`STARTGS`, замена JAR и создание точки отката не потребовались. MAIN3308, конфигурация, завершённый ночной observer и пользовательский WIP остались вне операций.

## K7. Знания, публикация и очистка

Два последовательных чтения 167 learned-файлов совпали побайтно. Снимок 46 509 048 байт, изменился 151 файл. Сохранены прежние PROVEN, успешные прибытия по прежним ключам, счётчики journeys и combat keys/receipts. 70 неподтверждённых записей вытеснены из полностью заполненных шардов. PROVEN `610858 → 611213`, arrivals `1202917 → 1212267`, journeys `17287 → 17461`. Fingerprint `46b8d2d574d0b6c48dcd84a5163c2953d227f9f36207bf769cbf26ead0b6a80c`.

Combat revision и receipts `1901 → 1987`, shared 278, personal 1424, profiles 330, experiments 0. CRC32C `6f899a48`, SHA-256 `47169a3a4052f228203152323e1a7d3a42c6d9637877e4720395418d27db11f0`. Точные staged blob IDs сверены с исходными байтами снимка. Дерево `37b1d6d41b54d4ac12c15816e117a2fb4434f0d6` подтверждено в отдельном commit `667956133f9ec03aa7274677a3948db0f3ec0f25`.

Отчёт составляет отдельный scoped commit в `feature/phantom-world`. Для разрешённой проверки baseline, scope и публикации использованы `git rev-parse`, `git symbolic-ref --short HEAD`, `git status --short`, `git worktree list`, `git for-each-ref`, `git ls-tree -r`, `git merge-base --is-ancestor`, `git fetch origin feature/phantom-world`, `git ls-remote origin refs/heads/feature/phantom-world`, `git diff`, `git check-attr` и `git archive` с точными путями. Для learned-only проверены `git hash-object --no-filters --stdin-paths`, `git read-tree HEAD` во временном индексе, `git --work-tree=<снимок> add --pathspec-from-file=<allowlist>`, `git diff --cached --name-only -z`, `git ls-files --stage -z`, `git diff --cached --check`, `git write-tree` и `git commit`. Для отчёта используется `git commit --only` с точным путём. Канал публикации `git push origin HEAD:refs/heads/feature/phantom-world` с обратной сверкой `git ls-remote`. Точный SHA отчёта и результат push сообщаются в финальном ответе.

- Mojibake-маркеры в изменённых текстовых файлах проверены, совпадений нет.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых текстовых файлах проверены, совпадений нет.

TEST33332 штатно завершён через `mariadb-admin` с подтверждением PID `13700` и освобождения порта. Удалён только `D:/Temp/Codex/PhantomWorld/PHANTOM-OFFSCREEN-NATIVE-CONTEXT-033/g033` после проверки маркера, путей, reparse points, процессов и открытых файлов. Удалено 31 455 файлов, 471 679 498 байт. Временные файлы и новые backup отсутствуют, cleanup-блокеров нет. Результаты приёмки сохранены в отчёте и знания в точном коммите. Работа над 034 не начата.
