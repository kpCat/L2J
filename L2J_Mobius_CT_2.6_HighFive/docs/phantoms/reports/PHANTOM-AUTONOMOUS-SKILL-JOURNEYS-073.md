# PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073 — повтор похода за навыком

16 декабря 2026, Europe/Chisinau. **SUCCESS / NO_DEPLOY / LIVE_NOT_OBSERVED**. Ветка `kpCat/L2J@feature/phantom-world`.

После временного отказа Decision снова выбирает доступный урок. В выделенной MariaDB проверены поход из FARM, покупка Power Strike 3:1 за 50 SP, STORE в движении, холодное чтение Player и намерения, возвращение без второй оплаты и урон от AutoPlay. Влияние на Bartz не измерялось.

## D1 · K0 — исходное состояние и границы
- Корень `D:\Codex\repos\L2J-phantom-world`, модуль M = `L2J_Mobius_CT_2.6_HighFive`. Только `M/dist` остаётся рабочим сервером. Origin `https://github.com/kpCat/L2J` эквивалентен адресу с суффиксом `.git`. HEAD, свежий origin и независимый ls-remote совпали с B = `4ed2f79059193f81edf89aa6d3f950c426313850`.
- GitHub compare от принятой 072 `0cc3358fce4c104511a7edded24c8c821d565ec0` до B дал +2/−0, 10 файлов. История через `ecd1ce587dd09e429b2f755f9689192e0d417745` сохраняет пул, наблюдение и исправления поиска Академии. Предок H = `f2e8a7c33dff37d7409d8b3e741147d5e7595276` подтверждён, diff 12 путей из CONTEXT до B пуст.
- `docs/phantoms/tasks/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073/MANIFEST.json` SHA-256 `B04C527FC4209DDC610197B16B8A2221426CE7F3598365E6098D27F2BE7F9DD0`, 8/8 по длине и SHA-256 до и после. Пакет оставлен локально.
- Игра по метаданным обоих Database.ini использует `127.0.0.1:33331/l2jmobiush5_phantom_test_131`. Служба MariaDB 11.4.13 на 3308 уже работала. Изначально локальных входов не было. После первого выпуска PARTIAL владелец явно разрешил отдельную схему, установку TEST и административные действия для её подготовки. Рабочий сервер и игровые БД исключены.
- Предварительная проверка на 3308 обнаружила в `l2jmobiush5_phantom_test` 124 таблицы, 104 персонажа, старый манифест на 121 скрипт и обе записи одного пользователя на loopback-хостах. Активных сессий 0. Имя с суффиксом `_073` тоже занято. Их содержимое и учётные записи сохранены. Для новой `l2jmobiush5_phantom_test_073j` и `l2j_phantom_073j@127.0.0.1` до создания подтверждены 0 схем, пользователей, прежних выдач прав и сессий.
- В 061 у 17/18 онлайн отмечался deadline. По этим агрегатам нельзя установить совпадение с выборкой по SP, направление движения или причину каждого тайм-аута. Профили Bartz не читались.

### Где пропадал повтор
В `PhantomAutonomousLearning.proposal` после проверки привязанного продолжения, компенсации и retry.after стоял отдельный запрет unchangedRouteFailure вне bound. При тех же object/class/index и route.context даже истёкший FAILED с learning.route.deadline отбрасывался до подбора урока. Хеш native-walk2 зависит от knowledge, политики, якоря, класса, индекса и скорости. Прирост SP, ревизия FARM и новое отдельное ребро разведки его сами не меняют.

У наставника submitWalkCorridor обходил learnedPath. Повтор ближайшего подхода без canInteract мог начать попытку заново. Пустой ответ ожидался и при потере заявки. Локальный learning.route.deadline измеряется в монотонных наносекундах в каждом направлении. DEADLINE_EXPIRED относится к работе очереди. Общий learning.native.deadline задан в epoch millis. Бюджет WALK учитывает удвоенную длину по прямой, 5 с на каждые начатые 3000 единиц и 30 с запаса. На поездку отведено от 8 минут по политике с пересчётом на два пути и минуту взаимодействия, максимум 30 минут. STORE приостанавливает активное время, календарный предел 24 ч.

## D2 — повтор и владение
1. Сначала сохраняются право на продолжение и уже разрешённый возврат. Затем retry.after ограничивает персонажа того же класса и индекса при смене ревизии FARM, SP и контекста. Тот же неподдерживаемый класс при неизменном маршруте остаётся закрытым. Временный отказ истекает даже без новых знаний. События разведки не будят все профили.
2. При исходе сохраняется retry.count 0…4. База отказа 4 × 30 с, затем три удвоения по образцу PhantomFarmRouteBackoff. Предел 960 с ограничивает повторные поиски и оставляет конечный срок. Старый FAILED считается одним отказом для того же маршрута, первичная проверка накопившихся старых записей ограничена 8/с на экземпляр. Успех сбрасывает счётчик. Компенсация сохраняет причину и срок. Чтение ничего не продлевает.
3. Точный набор ключей поддерживает старый формат, paused, journey.return и явный skill.learn. Максимум 15 из 16. Запись другого объекта и некорректные ограничения не разрешают действие. Новый старт проверяет действующий root, приоритет подготовки, SOLO, отмену и принадлежность. Во время ожидания без принятого действия FARM свободен.
4. Decision и PhantomGoalStore владеют родителем. Дочернюю learning.intent пишет PhantomAutonomousLearning через ProfileRows, кодек и mutateProfileComponentsAtomically с rowVersion и guardCompletion(SOLO). Конфликт сбрасывает кеш. STORE, executionCheckpoint и возобновление используют прежние границы. Жизнь Player привязана к материализации и её эпохе, шаг удерживает action lease. Повторная проверка после наград и расходов учитывает текущие SP, инвентарь, класс, индекс, состояние и Party. STORE и остановка освобождают свои заявки и MOVE. Yield сохраняет принятый эффект.

## D3 — движение
В существующей очереди submitLearningWalk сначала проверяет прямой ход, затем provenTravelWalk и штатный поиск. Используются направленные подтверждённые рёбра, проверки геометрии, этажа, instance, связок, исключений, дистанции и отмены. Обычный submitWalkCorridor сохраняет семантику. Перед MOVE сверяются позиция, принадлежность и текущая проходимость. Прогресс учитывается отдельно по точкам. Потерянный ответ, истёкший срок, исчерпанный поиск и недоступный учитель различаются. В пределах поездки исключаются до 16 застрявших рёбер, перебираются до 17 подходов и до 3 подходящих наставников с сохранением срока. Career использует прежний путь только для возврата.

## D4 — цена и возврат
В StartingClass/{HumanFighter,ElvenFighter,DarkFighter}.xml классы 0/18/31 открывают Power Strike 3, ранги 1–3 с уровня 5 по 50 SP. В items/02300-02399.xml проверен Squire’s Sword 2369, в skills/00000-00099.xml условие SWORD/BLUNT. Числа примера остались в проверках. На старте и у Trainer сверяются доступный следующий ранг, применимость, предметы и резерв. Для автономного урока сохраняется выбор одного ранга.

Живой Trainer.onAction предшествует PhantomProgressionService.learnClassSkill(CLASS). Проверка отмены учитывает SP с резервом и контакт. Штатный L2jProgressionBackend под блокировкой актёра проверяет учителя, класс и требования. PhantomClassSkillLearningTransaction.executeLocked блокирует строки, атомарно применяет предметы, SP и навык, сверяет результат после COMMIT. При неопределённом результате остаётся штатная сверка и блокировка. Этот код оплаты не изменён.

При уже достигнутом ранге ветка returning идёт домой без новой покупки. SUCCESS/IDEMPOTENT переводят к следующему шагу, где ранг проверяется по Player. Факт прибытия проверяется отдельно. При отказе вдали от поля допускается одна компенсация FAILED с journey.return 1 → 2. В поле сразу ставится 2. При завершении освобождаются demand и ожидание FARM.

## D5 — доказательства K1–K6
| Срез | Что наблюдалось |
|---|---|
| K1 PASS | На B реальный поставщик needsOrOwnsAutomaticIntent со старым FAILED learning.route.deadline, одинаковым route.context, объектом 90010901, классом 0, индексом 0, уровнем 5, 150 SP и мечом 2369 дал before=false, after=false, target=-, exit 1. После исправления тот же вход дал false → true и 3:1, exit 0. В расширенной сцене PhantomUtilitySelector и зарегистрированный обработчик при FARM 73/4 профиля 73001 приняли намерение 73/10 после ревизии 9 ровно одной записью даже при повторном тике и вытеснении. |
| K2 PASS | На границе due−1 и due для 120/240/480/960/960 с проверены кодек и срок. До допуска 150 → 151 SP, смена ревизии FARM, холодный кеш, 0 записей и 0 MOVE. Проверены старые и новые ограничения, пауза и восстановление, неверный владелец, неизвестный ключ, счётчик 7 и неподдерживаемый учитель. |
| K3 PASS | Отдельная плоская геоплитка Y=1008, Z=−32, instance 0. Прямое ребро X=1008 → 2064 исключено. До подтверждения поиск дал (2072,1016) → (2064,1008), после PROVEN — (1536,1008) → (2064,1008). Проверены обратное и запрещённое ребро, приоритет свободного прямого пути, отмена, чужая отмена и поздний ответ. Через учебный обработчик зафиксированы назначения MOVE 1536 и 2064, в промежуточном радиусе X=1486 урок не завершился. |
| K4 PASS в изоляции | Остановка через immobilized и сдвиг логического времени на stuckWindow вызвали detour. В X=2018 нет контакта, получен trainer.replan. На следующем подходе разрешено появление Trainer 30010 в X=2176 и подтверждено canInteract. Отдельно перебраны маски альтернатив и сохранение deadline. STORE снял MOVE и demand, после чтения продолжилась та же поездка. Без доступного NPC локальный сдвиг +3 мин дал конечный FAILED со сроком и без MOVE. Career проверен на месте возврата без создания урока. |
| K5 PASS | Seed и FARM 73007301, профиль 7 (новый идентификатор только в 073j), объект 268435465, Fighter 0, индекс 0, уровень 5, меч 2369. Из X=1008 вне радиуса приказ MOVE к 2064. Trainer 30010 в X=2176 принял обращение в X=1937. learning.skill.committed, дочерняя ревизия 10, Power Strike 3:1, SP 150 → 100. SQL и Player совпали. Состав инвентаря по object_id, item_id, count, loc идентичен. Отдельно для класса 18 подтверждён порог 150 SP с тестовым резервом 100. В оплаченной сцене действует обычный резерв 0. |
| K6 до покупки PASS | Отмена после onAction по lastFolkNPC сохранила 150 → 150, ранг отсутствует. Затем в фикстуре отдельно выставлены 149 SP как посторонний расход. При резерве 100 получено learning.lesson.unavailable, 149 → 149, обратный MOVE к 1008, прибытие X=1048, learning.native.failed_returned_to_farm. Всего 4 записи, FAILED и причина сохранены, return=2, повтор закрыт, исполнителя и demand нет. Проверены приоритет подготовки, Party, потеря допуска и несовместимый учитель. |
| K6 после покупки PASS | При движении к X=1008 выполнен dematerialize в X=1873. Через штатный lifecycle сохранена пауза. Прежний Player исчез из World, кеш действия вытеснен. Другой Player с тем же objectId загружен в X=1873. SQL и runtime дают 100 SP и 3:1. После нового WALK прибытие в X=1008, COMPLETED ревизии 11 в БД, одно событие ON_PLAYER_SKILL_LEARN, 100 SP. Родитель FARM не изменился. Повторный запуск штатного AutoPlay на том же корне дал первый удар по волку 20120, HP 107 → 92. |

В `PhantomPaidJourney073Checks` штатный DecisionEngine получает тики ACTIVE от проверки. Принятый профиль, персонаж, компонент, Trainer, транзакция CLASS, MOVE, STORE и AutoPlay настоящие. Контролируются начальная экипировка, баланс, запись прежнего FAILED ревизии 9, плоская тестовая геоплитка, один спавн наставника в изолированном снимке знаний и цель FARM. После старта координаты игроку не задаются. После проверки освобождения FARM тест вызывает `PhantomVisibleAutoPlay.start` так же, как до похода. До урона нет прямой команды атаки. Исчерпание 10 тиков шага даёт step.retry_exhausted, Decision продолжает то же принятое намерение. У DB-free сценария K1–K4 и отказов K6 строка Rows в памяти, JDBC отключён, время остановки моделируется.

### Отдельная TEST и воспроизведение
Вместо разрушающего prepare-phantom-test-db добавлен отдельный `PhantomIsolatedTestDatabase --create-only`. Дважды проверены метаданные до CREATE без IF NOT EXISTS. Вход администратора применялся только при подготовке. Установка выполнена выделенным пользователем через StrictSqlScriptRunner без DROP, на пустой схеме пропущены 18 DROP TABLE IF EXISTS. Временные CREATE и INDEX отозваны. Snapshot версии 1 содержит 127 скриптов и 249 исходных операторов, SHA-256 `C47556C256759F84EEC42720348D5A6A81DD222B8BE78749FA57704259E54309`. Три SQL-файла с иными концами строк в экспорте заменены точными байтами checkout только в S. Сверены все 127 файлов.

У пользователя TEST прямые права ограничены SELECT, INSERT, UPDATE и DELETE на одной схеме с экранированными подчёркиваниями. После создания проверка exit 1 выявила серверные права PUBLIC на `test` и `test_%`. Изменение общей роли затронуло бы других пользователей. Привилегии PUBLIC вне JDBC остаются. Для тестов Guard требует точное сочетание локального пути, имени, драйвера и URL с двумя перехватчиками Connector/J. Проверены запрет смены каталога и запрет SQL с чужой ссылкой на локальном псевдониме. Через другие клиенты этот барьер не действует.

Сохранены M/.phantom-local/{Database.test.ini,schema-manifest.properties}, ACL владельца и SYSTEM, вне Git. Проверка `--check` сверяет файлы, пользователя, DATABASE(), @@port, выдачи прав, конкуренцию и requireExactDatabaseMetadata до пула. Проверяется отсутствие занятых имён и аккаунта, удаляются только созданные фикстуры. После тестов в accounts, characters, items, character_skills, phantom_profiles, phantom_profile_components, character_subclasses и character_shortcuts по 0 записей, других соединений 0. Для повторения нужен свежий помеченный run на D: и один закрытый shadow S с точными исходниками, SQL, штатными ресурсами Git и парой сохранённых файлов в S/.phantom-local. Команды последовательно под JDK 25.0.4.1 / Ant 1.10.17, ActiveProcessorCount=3, ANT_OPTS=-Xmx1800m. Не запускать prepare-phantom-test-db.

```powershell
$S = "$run/HighFive"
$O = "$run/out"
$G = "$run/geoPaid"
Set-Location $S
ant -f "$S/build.xml" "-Dbuild=$O" "-Dant.executor.class=org.apache.tools.ant.helper.SingleCheckExecutor" compile-tests test phantom-db-guard-negative-control phantom-schema-freshness-negative-control phantom-decision-core-test phantom-progression-operations-test phantom-navigation-core-test phantom-progression-server-integration-test phantom-progression-durability-test
$cp = "$O/bin;$O/phantom-test/bin;$O/phantom-test/resources;$S/dist/libs/*"
Set-Location "$S/dist/game"
java -cp $cp org.l2jmobius.gameserver.phantoms.background.PhantomFarmRouteBackoffTest
New-Item -Type Directory "$G/HighFive/dist/game"
New-Item -Type File "$G/.geo-fixture"
Set-Location "$G/HighFive/dist/game"
java -Xmx1024m -cp $cp org.l2jmobius.gameserver.phantoms.navigation.PhantomRouteLearningChecks "$G/bank" --geo-fixture
Set-Location "$S/dist/game"
New-Item -Type Directory "$S/dist/game/data/geodata" -Force
Copy-Item "$G/HighFive/dist/game/data/geodata/20_18.l2j" "$S/dist/game/data/geodata/"
java "-Dphantom.module.root=$S" -cp $cp org.l2jmobius.tests.phantoms.PhantomIsolatedTestDatabase --check
javac -proc:none -encoding UTF-8 -cp $cp -d "$O/phantom-test/bin" data/scripts/handlers/bypass/npc/SupportMagic.java
java -Xmx2304m -cp $cp org.l2jmobius.gameserver.phantoms.player.PhantomSkillJourney073Checks "$G/HighFive/dist/game"
java -Xmx3100m "-Dphantom.module.root=$S" "-Dphantom.test.config=$S/.phantom-local/Database.test.ini" "-Dphantom.test.reports=$O/phantom-test/reports" -cp $cp org.l2jmobius.tests.phantoms.PhantomPaidJourney073Checks
Set-Location $S
ant -f "$S/build.xml" "-Dbuild=$O" jar
```

- Итоговые команды exit 0. Ant за 87 с, harness-unit 67/67 (внутренний lifecycle-failure-control намеренно вызывает две ошибки), Decision 42/42, Progression Operations 38/38, Navigation Core 51/51. Оба отрицательных контроля 1/1, ожидаемый внутренний exit 2 до драйвера. Server Integration 28/28 (20260725001), Durability 18/18 (13001302). FARM geometryChecks=1/180. В geoFixture нет Doors/Fence, в нативной сцене загружены 1301 дверь и 1 ограда. Недоступен необязательный снимок котировок Alt+B в сокращённом дереве.
- На исходниках B первый Ant exit 1 из-за неполного экспорта EnchantItemData/Groups. После добавления входов compile-tests и оба контроля exit 0, 156 с. Две попытки воспроизведения exit 1 на зависимостях обработчиков и source 8 у ScriptExecutor. Экспортированы скрипты, SupportMagic с новым switch скомпилирован только в тестовый выход. Затем регрессия K1 дала exit 1 → 0. Первая расширенная сцена exit 1 из-за выключенного pathfinding в pickup-фикстуре. После GeoEngineConfig.load в тестовой JVM три расширения и итоговый прогон exit 0.
- Первый выпуск 6199ba3 прошёл два набора без БД, три geoFixture и одну сборку jar за 44 с. После нового разрешения compile-tests за 40 с, обе DB-проверки прошли дважды. Промежуточные exit 1 исправлены после ошибки типа тестового помощника и обёртки SQLException от Connector/J в отрицательном контроле. Первая платная сцена проверяла ручной вызов lifecycle, затем подключён производственный мост. Вторая и итоговая сцены с ним прошли. Полный ant verify не требуется, запусков 0. Один итоговый jar продолжения за 28 с, SHA-256 `O/dist/libs/GameServer.jar` = `C6CB3A763535D8511C31FB49D68FA505968E0D93E46088C70F59AA994DC3D381`. Отдельного статического verifier в пакете нет. Входы и 13 защищённых файлов сверены дважды.

## D6 · K7 — состав, изоляция и выпуск исходников

F1 относительно M — первый адресный commit `6199ba3ff6ec4f4b0c703d2ca9d941161ed7e62d` с исправлением и проверками. F2 — разрешённое продолжение после изменения условий TEST, без дополнительных правок игрового кода. Оба включают этот отчёт и PhantomJourney073Scenario.java.

```text
java/org/l2jmobius/gameserver/phantoms/PhantomSystem.java
java/org/l2jmobius/gameserver/phantoms/navigation/PhantomNavigationService.java
java/org/l2jmobius/gameserver/phantoms/progression/PhantomAutonomousLearning.java
java/org/l2jmobius/gameserver/phantoms/progression/L2jPhantomLearningJourney.java
test/java/org/l2jmobius/gameserver/phantoms/navigation/PhantomRouteLearningChecks.java
test/java/org/l2jmobius/gameserver/phantoms/player/PhantomSkillJourney073Checks.java
test/java/org/l2jmobius/gameserver/phantoms/progression/PhantomLearningAlternativesChecks.java
test/java/org/l2jmobius/gameserver/phantoms/progression/PhantomJourney073Scenario.java
docs/phantoms/reports/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073.md
F2 также включает файлы test/java/org/l2jmobius/tests/phantoms/
PhantomTestDatabaseGuard.java, PhantomTestDatabaseBootstrap.java, PhantomHeadlessPlayerTestEnvironment.java, PhantomTestDatabaseProvisioner.java, PhantomIsolatedTestDatabase.java, PhantomTestSchemaFence.java, PhantomPaidJourney073Checks.java, PhantomHarnessUnitSuite.java
```

Начальное чтение — оба AGENTS, README, пакет целиком, мастер-план, CODEX_WORKFLOW_CONTRACT, TASK_PACKAGE_STANDARD, PHANTOM_CODEX_EFFICIENCY_STANDARD, последняя запись статуса 072, начало отчёта 072, строки 24–32 отчёта 061 и три класса из READ_SET. Далее по SOURCE_MAP проверены владельцы пути, транзакция, XML, guard, bootstrap, тесты интеграции и сохранности, build.xml и защита Ant. Отдельного файла паттернов не найдено.
Дополнительные адресные поиски rg и чтение символов (P = java/org/l2jmobius/gameserver/phantoms, T = test/P, R = test/java/org/l2jmobius/tests/phantoms) были нужны по следующим причинам.

- P/decision/PhantomGoalStore и PhantomExecutionHandoffStore.guardCompletion, P/profile/PhantomProfileRepository и PhantomProfileComponent, P/player/PhantomMaterializationService и PhantomMaterializedPlayer — сверить владельцев, версии строк и lease. P/background/PhantomVisibleAutoPlay.releasePreparationYield — освобождение FARM.
- P/navigation/PhantomNavigationProgressTracker.begin/observe, PhantomNavigation{Policy,Request,Route,Result,Point}, PhantomGeoTrainer.initialize — замер отсутствия прогресса, срок, изоляция памяти. В gameserver проверены data/xml/{SkillTreeData,NpcData}, model/actor/{Player,Creature,instance/Trainer}, GeoEngineConfig и действие NpcClick для условий урока, onAction и движения.
- T/player/PhantomPickup109Checks.Managed и loadRecallDatapack, PhantomShutdown103Checks.fixture, PhantomMatchedNative049Checks.equipStock, R/PhantomCombatServerIntegrationSuite — существующие примеры управляемого Player и экипировки. commons/database/DatabaseFactory.disableForProcess, gameserver/scripting/engine/ScriptExecutor, tools/OwnerConfig.ps1, gameserver/config/OwnerProfileVerifier — запрет JDBC и границы тестовой загрузки.
- Для продолжения изучены tools/phantoms/prepare-test-db.ps1, R/PhantomTestDatabaseProvisioner и R/StrictSqlScriptRunner, R/PhantomTestDatabaseGuard, R/PhantomTestSchemaManifest, R/PhantomHarnessUnitSuite и Connector/J 9.5 через javap для защиты SQL. R/PhantomProgressionDurabilitySuite.reload и listener, PhantomCombatServerIntegrationSuite.testOrdinaryShots061, P/player/PhantomMaterializationLifecycleBridge, P/decision/PhantomDecisionEngine.accept и P/background/PhantomVisibleAutoPlay.start — образцы для холодного чтения, события и урона.
SHA-256 в рабочем M до и после, без чтения содержимого активных банков знаний.

```text
dist\libs\GameServer.jar B761592BFEA373BBB6A97282A96090FABD52473FB5428487AFECBE559FDF48E6
dist\libs\LoginServer.jar E30A5CAE1536134D5F266FD91CDEA1DA4BFD9DF5002431A16AC0EA9BB9A4B501
dist\BUILD_INFO.json 334C2AC5BB4B85F72AC4FFAFD1C5DE823FCCF2E282378A8080A99EE8C670AA46
dist\game\java.cfg 58F43F6EDDA14E3611ECECB2CEE59CD665DCC20CD8BE0F34B20964C451E17A8B
dist\login\java.cfg 0349FA61141B37F5A07D2393253BE6BFDC9D1D02ED2B736616B72ECADD7D3AD1
dist\game\config\Database.ini 348F71AB1E262A314190ECF1AB9DB535190A8276393F91F6B9D6051296C084D7
dist\login\config\Database.ini 348F71AB1E262A314190ECF1AB9DB535190A8276393F91F6B9D6051296C084D7
dist\game\config\Custom\PhantomPlayers.ini 5AE886763A3D460B8C94E20EBE3D3ECADD3A51A7079DDB57A25450F22DEE00EE
dist\game\config\Custom\PhantomGeoTrainer.ini 151E56C8F9B99A4A487901D51F48561BA578772401AC43437C75E784A29E28C4
dist\game\config\OwnerConfig.json 117952B6E7ACABD404FD54F01C48127D3B172681F609B84FDD4871E1006586E2
dist\game\config\Server.ini 8774AD0EC04CC3A6F6AF7711DF8BA826C213D7C1637DEE60766108C5CC8E8EB8
dist\game\config\Interface.ini 7FB3F118039C5CD29DDB91AB6E3C3EB18AF510006FF83B3D93604CCC896777FB
dist\game\config\GeoEngine.ini D89D14874DB16AB7E852A028FE7AB31A01A0CD1EE808349E63EDB1C763697ACB
```

Помеченные `D:\Temp\Codex\PhantomWorld\PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073\{r16j,r16n}` убраны последовательно после проверки путей, владельца, ссылок, процессов и эксклюзивного открытия файлов. Первый выпуск — 236,3 МиБ и 258 386 байт логов. Продолжение — 235,9 МиБ и 209 245 байт логов. В M/.phantom-local/logs/PHANTOM-AUTONOMOUS-SKILL-JOURNEYS-073/ сохранены evidence073.txt и native073.txt для сверки прогонов. Кандидаты JAR удалены. Остались только подготовленная TEST, её входы и эти выписки. Своих процессов, подключений, резервных копий и препятствий очистке нет. Деплоя и запуска серверов не было. Конфиги игры, Академия 072, георазведка и службы не менялись. Computer Use не использовался.

### Git
Основание — поручение владельца, AGENTS и LIVE_AND_GIT. F — пути F1 либо F2 с префиксом M/, C — 12 путей из CONTEXT относительно M, включая XML. B и H определены в K0. Команды из корня, кроме явно модульных срезов.

```text
git remote get-url origin
git symbolic-ref --short HEAD
git status --short --branch
git fetch origin
git ls-remote --exit-code origin refs/heads/feature/phantom-world
git rev-parse HEAD refs/remotes/origin/feature/phantom-world
git merge-base --is-ancestor B HEAD
git merge-base --is-ancestor H HEAD
git log -3 --format="%H %P %s"
git worktree list
git diff --name-only H B -- C
git status --short -- java test build.xml
git status --short --branch -- F
git status --short -- <точные каталоги логов 073, тестовых входов, db_installer/sql и migrations>
git diff <родитель> HEAD -- F
git diff --stat -- F
git diff --check -- F
git diff -- F
git add -- F
git diff --cached --check -- F
git diff --cached --stat -- F
git diff --cached -- F
git commit --only -m "phantom(task-073): retry timed-out trainer journeys using proven walks" -- F1
git commit --only -m "phantom(task-073): verify paid trainer journeys and FARM recovery on isolated TEST" -- F2
git push origin HEAD:refs/heads/feature/phantom-world
git ls-remote --exit-code origin refs/heads/feature/phantom-world
```

Для изоляции из M использовались `git ls-tree --name-only HEAD ./dist/` и срезы libs/, game/data/, game/data/stats/, game/data/phantoms/, также `git ls-tree -d --name-only HEAD:./dist`, `git ls-tree -d --name-only HEAD:./dist/game/data`, `git ls-tree --name-only HEAD:./dist/libs`. Вариант `git archive HEAD:./` из модуля не нашёл build.xml. Успешный экспорт из корня без файла архива — `git archive HEAD:L2J_Mobius_CT_2.6_HighFive <входы> | tar -xf - -C $shadow`, где $shadow = S. Сначала использован B с точными правками F1. При продолжении — 6199ba3 с правками F2. Объединённый список входов приведён ниже.

```text
build.xml java test tools/AntBuildPaths.java tools/OwnerConfig.ps1 tools/phantom-runtime/combat-training dist/libs dist/game/config dist/game/data/xsd dist/game/data/stats dist/game/data/phantoms/life dist/db_installer
dist/game/data/EnchantItemData.xml dist/game/data/EnchantItemGroups.xml dist/game/data/CategoryData.xml dist/game/data/SkillLearn.xml dist/game/data/ElementalAttributeData.xml dist/game/data/EnchantSkillGroups.xml dist/game/data/ItemAuctions.xml dist/game/data/Recipes.xml dist/game/data/phantoms/progression
dist/game/data/scripts/handlers dist/game/data/Doors.xml dist/game/data/zones dist/game/data/mapregion dist/game/data/custom dist/game/data/teleporters
dist/game/data/scripts
dist/game/data/EnchantItemOptions.xml dist/game/data/InstanceNames.xml dist/game/data/instances
dist/game/data/Routes.xml dist/game/data/FenceData.xml
dist/game/data/html/trainer dist/game/data/PetSkillData.xml dist/game/data/LevelUpCrystalData.xml dist/game/data/lang dist/game/data/CursedWeapons.xml dist/game/data/StaticObjects.xml dist/game/data/DimensionalRift.xml dist/game/data/Seeds.xml dist/game/data/MerchantPriceConfig.xml
```

Первый fetch в песочнице exit 255, разрешённый повтор exit 0. Начальный status предупредил об ограничениях доступа к частным каталогам combat-training. Чужие изменения VillageMaster, ClanMember, TASK109, Studio, конфиги и знания оставлены на месте. Первая проверка diff нашла CR на изменённой строке PhantomSystem, после точечной правки exit 0. Первый push и ls-remote подтвердили 6199ba3. После дополнительного разрешения выполнено второе адресное изменение. Полный SHA его кода и отчёта, push и независимый remote HEAD фиксируются в итоговом сообщении. Перед публикацией сверяются HEAD и свежий origin.

- Mojibake-маркеры в изменённых файлах проверены. Полный набор, совпадений нет.
- Escaped Cyrillic в изменённых файлах проверены. Включая XML в обоих регистрах, совпадений нет.
- Продолжительность около 63 минут активной работы, расход Goal около 540 тыс. токенов на момент отчёта. Превышение ориентира 500 тыс. токенов связано с отдельным разрешением после PARTIAL, подготовкой второй изолированной среды, проверкой PUBLIC и добавлением платной интеграции по фактическим границам STORE и FARM.

### Граница приёмки
Критерии K0–K7 проверены с учётом дополнительного разрешения на отдельную TEST в изоляции. Имена и лимиты на Bartz не изменены. Отдельного решения владельца требуют установка, наблюдение частоты повторов, длительности пути и оплаты в реальном мире. Следующий Goal не начат.
