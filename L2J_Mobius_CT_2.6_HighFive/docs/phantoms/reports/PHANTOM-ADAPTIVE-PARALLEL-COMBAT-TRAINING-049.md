# PHANTOM-ADAPTIVE-PARALLEL-COMBAT-TRAINING-049

4 декабря 2026, EET. **PARTIAL.** Действующий trainer Bartz совместимо обновлён с 048 до 049. Конечный план завершён, новые парные исходы сохранены, опубликованы два проверенных точных SIM-предпочтения. Нативный A/B с изменившимся выбором и квитанцией исполнения отсутствует. Действующий GameServer использует 047.

## D1 / K0. Исходные факты

- Точечный fetch, отдельный ls-remote и merge-base подтвердили исходную `feature/phantom-world` на `6671a8077108593ea26010517bb1d2efac6596fd`. Длина и SHA-256 всех восьми файлов пакета совпали с manifest. Пакет прочитан из `L2J_Mobius_CT_2.6_HighFive/docs/phantoms/tasks`.
- Status 048 уже был `COMPLETE / CURRICULUM_COMPLETE`, worker отсутствовал. Корпус занимал 51 974 726 байт и содержал 57 952 пары, 102 311 SIM damage receipts, 179 graded и 39 linked кампаний. Посещены 3 559 graded и 775 linked предложений, остаток обоих курсоров равен нулю. Status зарегистрировал 4 330 принятых и 4 отклонённых рецепта, 9 256 наблюдавшихся сочетаний контекста и действия. Эти числа измеряют разные вещи. В отчёте 048 для исходного экспорта зафиксированы 14 квалифицированных сравнений по целой сцене и ноль точных диапазонов.
- Read-only `STATUS.cmd` подтвердил GS 24568, LS 20212 и SQL33331 20424 на loopback. Physical scouts наблюдались при 128 ordinary, 32 dedicated leases и фактических 160/160 физических местах. Heap max 12 ГиБ, очередь пути 0. NATIVE V2 был ACTIVE, boot `ece51205-9958-48a0-a55e-378f25e65127`, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, очередь и pending V2 на снимке равны нулю.

## D2 / K1. Конечный план

Три принятые low-level graded stock-фикстуры выбраны в порядке прежнего журнала. В выборке есть фактическое историческое исполнение skill, совпадающий recipe digest, отсутствие бафа и боеприпасов, обычная атака и конечный список точных рангов. Каждой фикстуре назначены четыре диапазона стартовых ресурсов. Прежние graded и linked Plan/Done, proof chain и legacy-смысл пары сохранены. Linked owner-only/coupled остаётся в корпусе 048. Его перенос на новые адаптивные диапазоны и покрытие остальных исторических точных сцен в 049 открыты.

На каждый matched-блок один seed и одни HP/MP для всех opener. Обычная атака с тем же follow-up входит в набор contenders. Basic-only записывается как прежний ориентир. Контрольные точки 8/16/32/64. Приоритет у выживания, затем победы, затем эффективности с материальным порогом 5% и учётом времени, остатков HP/MP и расхода. Для значимости используется двусторонняя точная оценка знаков с поправкой на число пар сравнений, критериев и контрольных точек. Эквивалентность требует односторонней верхней границы вероятности материального расхождения ≤15%. Терминальный результат фиксируется отдельно от исходов. В pilot все ячейки дошли до 64 блоков. Раннее завершение на однозначном преимуществе проверено отдельным focused-тестом.

| Точный план Bartz | Значение |
|---|---|
| SHA-256 | `b435c2daddedb32ef2bb582ee7f1200767b9db39715b5b5934aab3eff785b8ce` |
| Предел | 12 ячеек, 768 matched-блоков, 256 МиБ с резервом на запись и компактацию |
| Время EET | Старт плана 04.12 в 22:22:45.757, цель 05.12 в 22:22:45.757, hard deadline 06.12 в 22:22:45.757 |
| Итог | 2 PREFERRED, 1 EQUIVALENT, 9 BUDGET_INCONCLUSIVE; TODO/RUNNING/PAUSED/UNSUPPORTED/CUT_OFF по 0 |

## D3 / K2–K3. Совместимость, параллельность и бюджет

- Один штатный operator lock, один worker lock и один процесс. В legacy-ветке serial выбор и ordinal предшествуют pure rollout, затем порядок возвращается одному writer существующего registry/store. В 049 один writer атомарно фиксирует matched-блоки, проверяет их schedule/seed/HP/MP и записывает отдельный terminal marker. Cold open проверяет checksum полного журнала и воспроизводит первую и последнюю строку каждой занятой ячейки. Адаптивные блоки хранятся отдельно от damage receipts.
- 048→049 сначала проверен в полностью изолированном RuntimeRoot, затем один раз применён на Bartz. Старый и новый cold Verify на том же закрытом корпусе дали 57 952 / 102 311, прежние registry и store lineage, точную принадлежность квитанций и отсутствие pending. До переключения селектора сверены байты списка checkpoint. Проверка возобновления сохранила пропущенный через Stop прогресс, неизменяемый лимит и тот же план. Foreign pin отклонён. Фиксированные часы проверили жёсткую границу в 48 часов. Отдельный тест проверил ошибку вычислителя и повтор всего списка запросов.
- Новый artifact pin `8e6d147b201c8f8b0cc2d86b564bc5e33ab587b75d3f874687c0a15b68ea90ab`. Новый selector lineage `c762cbd294f3a96397bb0642caf83e34aaaa5cb9286c515795bc4720cbb3f626`. Исходный input pin `46e6d54f2d5c7597e93c3ee152e2e491afd61b84a920d832a41c073957ad491b`. Selector 049 указывает на предыдущие artifact и lineage pins. Архив соответствует закрытой точке до 049.

| Домен | Receipt SHA-256 | Proof SHA-256 |
|---|---|---|
| Graded | `a51d9fcea807bb51037ee252189769980445163f34e3dac8434cd1dc61369154` | `092160903ea3e34103a085cc5ffebccf4ad688532b7a4fd1a654a6a9dd2011b1` |
| Linked | `3e2518225a88e6106a08498b0c08658abc45993e56c22ebb69680d63a4ad7d2d` | `bfcc1228401dfb91e6f2b7e25d5b5433a5d28d7ac0a82a1491c6cf5c783afa50` |

На реальной stock-фикстуре class 1 / level 22 / gear 2499 / target 18320 одинаковые 128 блоков дали одинаковые упорядоченные исходы и отпечатки. Worker 1 выполнил rollout за 59,423 мс, worker 4 за 17,599 мс. Загрузка и захват заняли 14 072 мс. Изолированный контрольный запуск прошёл до terminal с 768 блоками. На Bartz startup и capture заняли 16 930 мс, adaptive compute 137 мс, durable commit 247 мс. Полный запуск занял 25 961 мс, около 29,6 блока/с с загрузкой. Process CPU 46 687 мс, sampled peak heap 821 973 448 байт. Лаунчер выставляет BelowNormal. Health регулирует вычислительные линии от одной до настроенного потолка. Замер и пилот выполнены при потолке четыре. Режим шести на Bartz не запускался.

## D4 / K4–K5. SIM и NATIVE

Старый v1 SIM-экспорт остался на прежнем SHA-256 `362dc08008eedf21a99b0ffd0c42c293db82df54ba9b6868cea4e2fbfa857c3a`. При terminal опубликован отдельный immutable matched SIM v2 на 894 байта. SHA-256 `55f725b2fdaf202c508b052b8c719407b26268c5e718d17a92f37da468802400`, stock pin `1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae`, checkpoint `b52a453185ec686f40b828fb1f1c3bdb88c48715113c72b97334b5c796cef4e4`. Cold readback для обоих опубликованных сравнений подтвердил обычную атаку при class 1 / level 22 / gear 2499 / target 18320, HP/MP 0/1 и 1/1, по 64 новых matched-блока. В профиле сравнивались также skill 3:9 и 255:3. Явно проверены stale, foreign stock, несовместимый target и порядок альтернатив. Архивный v1-reader прошёл свои негативные контроли.

В новом коде `phantom.combat.sim049=SHADOW:<sha256>:<stock>` читает только закреплённый immutable файл через существующий checkpoint owner. На Bartz свойство не выставлялось. NATIVE decision telemetry в кандидате различает provenance, target/actor scope и state, HP, autoshots, постороннего атакующего, эффекты, threat, deadline и причины неуспешной повторной проверки. Счётчики AUTO_SHOTS, TARGET_EFFECTS и OTHER_ATTACKER проверены в focused-тесте. NATIVE и SIM имеют отдельные источники и представления.

**K4 PARTIAL, K5 NOT_RUN для native A/B.** Cold readback проверил выбор по точной SIM-строке. Для использования её в GS остаются точная нативная проекция, повторная проверка перед dispatch и контролируемая квитанция отличающегося реального действия. `ADVISE` в кандидате отсутствует. Typed-распределение на действующем GS и естественное применение SIM имеют статус NOT_OBSERVED.

## D5 / K6. Bartz и страховка

| Status EET | Новые matched-блоки | Worker | Состояние |
|---|---:|---:|---|
| 22:22:50.060 | 64 | 4 | RUNNING, ETA 32–228 с по текущему темпу |
| 22:22:55.314 | 768 | 4 | COMPLETE / CURRICULUM_COMPLETE, оставшаяся работа 0 |

PID 19944, run `ef5affc1-1f1b-4e22-9743-e2d071714f93`, завершился штатно. Постоянный корпус после публикации 52 408 553 байта. Активная версия trainer и завершённый план сохранены в существующих `dist/tools/combat-training` и `dist/learned/combat-training`. Штатные команды управления `BartzCombatTraining.ps1 Status`, `Start -Workers 4`, `Stop`, `Verify`, `Export`. Повторный Start прочтёт тот же terminal. Отдельный GS-only деплой имел статус NOT_RUN по K5.

Финальный STATUS подтвердил прежние GS/LS PID и времена старта, SQL33331 PID, код 047. SHA-256 GS `517fb8148d513cfe3a55cc9c9b4beba3ea1770b0a4a2e99d306ce170141be50`, BUILD_INFO `6b30271d1b3c5904306bafe3911ef1e8ce4d81ad868f8b0cb44b909a2cc74f79`, java.cfg `d650112800dda0925d8232f28139e598ba029fb328769f3c58fcb2b20e662833`. Сверены конфиги PhantomGeoTrainer/PhantomPlayers/OwnerConfig и WIP VillageMaster/ClanMember. Live config, SQL и MAIN3308 исключены из записи. Точный актуальный census READY/shops/profile7 и pending Player STORE отдельно не проверялись. Все их рабочие данные оставлены под прежними владельцами.

Проверенный архив `D:/Backups/PhantomWorld/PHANTOM-ADAPTIVE-PARALLEL-COMBAT-TRAINING-049/g049/checkpoint.zip`, 39 203 398 байт, SHA-256 `f407ffdd825a4092897c98d8d840c4e63c02fa26b6dd9530bdd4930e1676e2b8`. В архиве прежний selector, оба исходных комплекта runner, старый corpus и export. Члены архива и их SHA сверены при Upgrade. Для воспроизведения rollback-точки сверить внешний SHA, извлечь в отдельный маркированный root, проверить `SHA256SUMS.tsv`, собрать `trainer-corpus`/tool со старым selector и использовать тот же pinned stock. Ожидаемый результат Verify указан в D3. Рабочий 049 corpus содержит более поздние matched-блоки и остаётся в действующем root. Восстановление поверх него запрещено.

## D6 / K7. Проверки, scope и доставка

- Ant 1.10.17 / JDK 25. `ant -f <shadow>/build.xml jar combat-trainer compile-tests` — exit 0, OwnerConfig 38/38. Build shadow собран из отслеживаемых входов 6671, восемь локально изменённых входов получены по baseline и сверены с blob SHA. При подготовке отдельно добавлены четыре входа XML/XSD для штатного OwnerConfig. Полная DB-backed verify не запускалась.
- `PhantomCombatTrainingContinuity048Checks`, `PhantomSimTactics048Checks`, `PhantomCombatTraining049Checks` — exit 0. Дополнительный focused javac/readback проверил фактически опубликованные поколения isolated и Bartz. PowerShell Parser для двух лаунчеров — exit 0. Холодная сверка Upgrade и короткий pilot прошли сначала на изолированной копии, затем на Bartz. Автопроверка отклонила первый подготовительный вызов Upgrade с live RuntimeRoot. Повторный тест использовал полностью отдельный RuntimeRoot под scratch.
- Scope коммита включает два лаунчера, `CombatTrainingMain` и `CombatTrainingAdaptive`, семь Java-файлов Combat и один focused runner, плюс этот отчёт. Сборка, learned, exports, backups, конфиги и пользовательский WIP за пределами Git scope. 050 не начиналась.
- Git использован по LIVE_AND_GIT и bounded scope. `git rev-parse HEAD`, `git rev-parse refs/remotes/origin/feature/phantom-world`, `git symbolic-ref --short HEAD`, `git status --short --untracked-files=normal`, `git status --porcelain --untracked-files=no -- <paths>`, `git worktree list`, `git ls-tree [-r --name-only] 6671a8077108593ea26010517bb1d2efac6596fd -- <paths>`, `git merge-base HEAD refs/remotes/origin/feature/phantom-world` обслуживали baseline, WIP и инвентаризацию shadow. `git diff --stat -- <paths>` и `git -c core.whitespace=cr-at-eol diff --check -- <paths>` проверяли scoped diff. Для доставки используются `git add -- <allowlist>`, `git commit --only -m <subject> -- <allowlist>`, `git diff-tree --no-commit-id --name-only -r HEAD`, `git push origin HEAD:refs/heads/feature/phantom-world`. Точечный `git fetch origin feature/phantom-world` и независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world` сверяют ref. Итог доставки подтверждается отдельным remote readback в финальном отчёте чата.

### Проверка mojibake

Mojibake-маркеры в изменённых файлах проверены отдельным поиском полного списка AGENTS.

### Проверка escaped Cyrillic

Escaped Cyrillic в изменённых файлах проверена отдельным поиском Unicode и XML escapes по AGENTS.

### Очистка

Scratch `D:/Temp/Codex/PhantomWorld/PHANTOM-ADAPTIVE-PARALLEL-COMBAT-TRAINING-049/isolated-01`. После проверки canonical path, маркера, отсутствия reparse points, живых Java-процессов и занятых locks удалено 468 885 737 байт. Own scratch workers 0, открытых writers 0. Долгосрочные артефакты перечислены в D4–D5, build/test логи и временный архив изолированной проверки удалены.
