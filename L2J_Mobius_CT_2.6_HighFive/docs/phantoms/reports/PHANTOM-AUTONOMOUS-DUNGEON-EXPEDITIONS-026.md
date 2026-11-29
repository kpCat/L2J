# PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026

29 ноября 2026 года · `feature/phantom-world` · **PARTIAL**

Проверенная часть кода зафиксирована в `d3bd74e3aac76af83ba34f2601985f0046c2a0c1`. Автономная экспедиция Rift и групповой запуск Kamaloka57 остаются открытыми. Bartz работает на установленной поставке 025.

| Требование | Результат |
| --- | --- |
| D1 | PARTIAL. При перепланировании solo FARM готовый SSQ-спот сравнивается с обычным фармом по XP/SP, уровню, пути туда и обратно и текущей боеспособности. Действующие приоритеты явных потребностей в материалах и клановом луте учтены. Общий offer Rift/Kamaloka и взаимное исключение с 025 отсутствуют. |
| D2 | PARTIAL. Использованы 17 связей 016, разрешение штатного Ziggurat, проверка актуального маршрута и существующие native travel/FARM owners. Проверены правила допуска и сравнение спотов. Две нативные цепочки с фактической посадкой, боем и выходом не наблюдались. |
| D3 | PARTIAL. Наблюдение боя сверяет текущую Party, положение в комнате и принадлежность спавна точной нативной сессии Rift. Существующий `rift.prepare` по-прежнему завершается при READY. Автономные допуск с оплатой, переходы комнат, бой и выход не реализованы в этой части. |
| D4 | PARTIAL. QuestInstance различает старый reuse и победу. Штатный callback Kamaloka57 публикует смерть точного босса до reuse. Владелец цели сопоставляет goal ID, revision, actor и instance, наблюдавшийся до завершения. Нативная групповая экспедиция, её выход и cold reconciliation не проверены. |
| D5 | PARTIAL. Маршруты 11–13 разделяют SSQ, Rift и Kamaloka57 для точных квитанций прямого урона в формате v1. В Rift учитываются tier и наблюдаемый тип комнаты. Cold load сохранил обычный контекст. Автономные групповые награды, выход и ordinary readmission остаются открытыми. |
| D6 | PARTIAL. Проверены baseline, ancestry, агрегаты, установленная пара и стабильный снимок знаний. STOP/START и установка 026 не проводились. |

| Gate | Факт |
| --- | --- |
| K0 | LIVE_OBSERVED для read-only baseline. Manifest 8/8 по размеру и SHA-256. Свежие origin и FETCH_HEAD `352d19f41a0ce49bc70005328c818c194d595014`. В ancestry входят `1101eb82533`, `b37eae1bc9`, `6b6c36cf40`, `89dab5ff9e3`. |
| K1 | TEST_OBSERVED для сравнения SSQ 3/3. Согласие, общий offer и exact handoff Rift/Kamaloka не доказаны. |
| K2 | TEST_OBSERVED для `DungeonGatekeeperAccessChecks` 6/6. Native entry → combat → exit NOT_OBSERVED. |
| K3 | PARTIAL. На закреплённых seeds рабочие классы и установленный 025 дали одинаковые 4/5 `rift-roster-readiness`, 1/3 `rift-travel-readiness` и 1/2 `rift023c-route-replan`. Сценарии, ожидающие готовый состав, встречали `NEEDS_ROLE`. Нативная цепочка NOT_OBSERVED. |
| K4 | TEST_OBSERVED для четырёх проверок reuse и точной SHA-привязки каталога, NPC 30332 и event 0. Group entry/boss/reward/exit NOT_OBSERVED. |
| K5 | TEST_OBSERVED для v1 ordinary/dungeon cold load, Party Tactics 22/22 и Combat Action Ownership 38/38. Room generation наблюдается в памяти и пока не управляет admission действий экспедиции. |
| K6 | PARTIAL. JDK 25 с classpath штатного Ant скомпилировал 2462 production и 577 test files, exit 0. После ревью изменённые Java-классы и скрипт скомпилированы повторно, SSQ 3/3 и Kamaloka 4/4, exit 0. `ant verify`, final JAR и DB-backed native fixtures не запускались. |
| K7 | NOT_OBSERVED для 026. Порты и окна работающей поставки 025 подтверждены. |

## Bartz и сохранность

- SQL `127.0.0.1:33331`, PID 18764, схема `l2jmobiush5_phantom_test_131`, datadir `.phantom-local/logs/TASK131/sql-lanes/owner-play-002/sql-task131/data`. Агрегаты дали 5000 READY, 128 ordinary уровней 2–8, 32 зарегистрированных ALWAYS scouts, 32 online в повторном срезе, cap160, 200 лавок, 24 quarantine и 0 pending owned STORE. Saved HP=0 у 1218 offline и 0 online в первом срезе. Профиль 7 сохранил 141343 EXP и 6875 SP. SSQ AltOpen для обоих типов включён, RiftMinPartySize=2.
- GS PID 4376 на 7777, heap 12 GiB. LS PID 10736 на 2106 и 9014. Подтверждены окна `Mobius - GameServer` и `Mobius - LoginServer`. Установленные GameServer.jar и BUILD_INFO.json имеют SHA-256 `238C6D244500C0B2EF32EEDF4A34E4C616D2E606AA733CC97FAB97228EE1CC57` и `11F040888AA6A5A31CD3619517C5503366CEA372AC8A7FEAC473E0B9F6D67092`. В checkout обновлены исходник скрипта Kamaloka и его каталог. Работающая JVM сохранила загруженную поставку 025.
- MAIN3308, процесс GS, SQL-данные, настройки TRAIN, rates и QoL остались вне операций записи. TEST33332 не запускалась. WIP `VillageMaster.java` и `ClanMember.java` сохранён, компиляция использовала два соответствующих blobs baseline. Новый backup без установки не создавался.

## Снимок знаний от 17:30:57 EET

Два совпавших чтения 168 файлов без STOP. GeoData fingerprint `46b8d2d574d0b6c48dcd84a5163c2953d227f9f36207bf769cbf26ead0b6a80c`. SHA-256 payload проверены. В 162 регионах 478552 PROVEN (+7012), успешных прибытий 707756 (+12643). Journeys 25017/7571 (+504/+50), из завершённых 7 межрегиональных. Счётчики по прежним ключам сохранились, удалены 1007 строк без PROVEN.

Experience v1 revision 683 (+20), shared 186, personal 512, profiles 112, contexts 117, experiments 0. Все предыдущие ключи статистики присутствуют. CRC32C `f50eee0c`, SHA-256 `81617e1a7d8d200749ec7b8e2009d97a2b50fcd05a6b97aee1e5574d2c5fd2a2`. Свежие точные bytes 156 файлов подготовлены для отдельного knowledge-only commit. Live `experience-v1.previous` read-only проверен отдельным CRC-срезом.

## Scope и диагностика

- Java scope состоит из SSQ planner/history, Rift room/session observation, Combat experience/tactics и трёх QuestInstance-классов. Скрипт Kamaloka и его каталог проверены вместе. Scoped commit также содержит три адресных тестовых файла. SQL-миграций и новых зависимостей нет.
- Read-first включил 8 файлов пакета, проектные инструкции, 025 и 12 основных путей из READ_SET. Дополнительное чтение точечных символов потребовалось для writer audit Party/Rift, codec, native Kamaloka, сборки и изоляции SQL. Объём чтения и поиска превысил ориентир READ_SET. К моменту фиксации кода учтено около 462 тыс. токенов и 26,5 минуты, включая независимое ревью, две компиляции и сверку 168 learned-файлов.
- Первый полный javac включил HikariCP sources JAR. Повтор использовал состав classpath штатного Ant. Первый Rift-прогон получил seed 026 и был повторён на закреплённых seeds с baseline. Падение первоначальной v1-проверки устранили использованием точного пути accepted cast → damage receipt. Каталог Kamaloka повторно проверен после LF-нормализации SHA.
- Mojibake-маркеры в изменённых файлах проверены.
- Escaped Cyrillic в изменённых файлах проверены.
- Рабочий scratch `D:\Temp\Codex\PhantomWorld\PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026\goal026-r01` до уборки занимал около 98 МБ. Компактные квитанции для приёмки сохраняются в `.phantom-local/logs/PHANTOM-AUTONOMOUS-DUNGEON-EXPEDITIONS-026/`.
- Для кода использованы `git add -- <14 точных путей>`, `git -c core.whitespace=cr-at-eol diff --cached --check`, `git diff --cached --name-only`, `git commit --only` и `git diff-tree --no-commit-id --name-only -r HEAD`. Публикация разрешена в `feature/phantom-world` обычным push и только с проверкой свежего readback.
