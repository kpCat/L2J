# PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054

**K3 PASS по уточнённому критерию. K6 PASS после восстановления Bartz.** Проверенный кандидат 054 установлен, LS и GS запущены штатно, MariaDB PLAY сохранила PID и время старта. Подтверждены NATIVE и загрузка обоих поколений SIM. Оплаченное исполнение SIM053 подтверждено контролем K3. В естественном окне Bartz `PAID_APPLIED=0`.

## D1 / K0. Исходное состояние

Ветка `feature/phantom-world`, baseline `57bf242a41df0bdbf93a9bb46667203e09c147f2`. После `git fetch origin` отдельный `git ls-remote` прочитал тот же SHA, проверка ancestry вернула exit 0. Пакет из каталога `docs/phantoms/tasks/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/` внутри High Five сверён с восьмью записями SHA-256. Пользовательские изменения `VillageMaster.java`, `ClanMember.java`, Studio и локальные конфиги и данные учтены в границе checkout и публикации.

Первый `BartzCombatTraining053.ps1 Status` подтвердил RUNNING/HEALTHY, PID 22000, курсор 3 574/7 769 закрытых слотов, 1 253 136 matched blocks, 648 852 блоков с оплаченным положительным попаданием, 1 038 ячеек PREFERRED. Тренировочное покрытие содержит 103 профессии, 4 271 допустимых пар класс/уровень и 43 749 строк unlock/rank. Диагностический префикс классов 0/6 и 18/9 воспроизведён на sealed runner с исходными отпечатками и порядком действий.

05.12.2026 в 22:23:21 EET 053 естественно перешёл в COURSE_COMPLETE, writer PID 22000 завершился. Закрыто 7 769 из 7 769 слотов, 2 172 080 matched blocks и 1 071 253 charged blocks. Ячейки дали 1 688 PREFERRED, 20 791 EQUIVALENT, 11 877 BUDGET_INCONCLUSIVE и 22 676 UNSUPPORTED. SHA terminal `b5870f9f9970bd231b56937554ad86025c11d43ce481d0b728709622a2c9185b`, publication `03d0d5b5e9f75fadaa13d2876b45aa16a83859c6833b941fdb4033b150e6496d`. Restart и новый курс отсутствуют в выполненных действиях.

Штатный STATUS подтвердил GS 25924 и LS 26812 с временами старта UTC ticks 639320906832013617 и 639320775938901891. SQL PLAY слушал 127.0.0.1:33331, PID 19068. Read-only `safety049` от 22:06:09 EET прочитал 5 000 READY, 24 INCONSISTENT и 200 durable shop owners. Срез от 22:06:41 EET дал 199 shop owners. Профиль 7 подтвердил INCONSISTENT, rev9441, online 0, lastAccess 1795560939093, level13, EXP141343/SP6875/HP272/MP280 и фоновый SHA `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. Совпали 17 защищённых SHA из preflight 052 и найдены 203 Geo-файла. Срез 22:09 EET зафиксировал V1 rev2934, V2 ACTIVE с 492 native receipts, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, NATIVE shotAware и FOLLOW 049 ADVISE/VERIFIED.

## D2 / K1. Immutable handoff

`CombatTraining054Export` проверяет исходный ledger 053 и publication TSV на sealed runner, восстанавливает только квалифицированные контексты и сверяет исторические отпечатки фактов и порядок рангов. `PhantomShotSimIndex` проверяет SHA и проверяемые границы при холодном открытии. Публикация индекса сохраняет терминальную атрибуцию и допускает закрытые PREFERRED. Несогласованные предпочтения дают консервативный fallback. Индекс ограничен 32 MiB и общим лимитом learned 256 MiB, числом строк по исходному плану и отдельным лимитом действий.

Проверка исходного terminal и всей цепочки сегментов, перенос и холодное открытие прошли за один запуск `CombatTraining054Export` с exit 0. Проверенный индекс `3557b78217511c0f843984261d408bff825d8a1922b986d157c4b1ac329850ee.shot-sim` занимает 287 761 байт и содержит 1 520 PREFERRED, в том числе 855 paid и 665 NONE. 168 исходных PREFERRED пропущены по границе экипировки, расхождений при повторном захвате нет. Проверка использовала исходный stock `1e1abfdd8989efe187541430a564b75c05a71aab165f41274b686bd5b77b2aae`, plan `d71f6dac6cfcc37111e48fd46d68c3f81b2fffd41b264eacc051b2872bd349c2` и sealed runner 053. Compile делался `javac -proc:none` для двух точных классов экспортёра с original 053 runner и reviewed JAR. Original 053 не пересчитывался, а исходный курс и инфраструктура trainer использовались read-only.

Закрытый источник содержит 6 820 capture, 949 явных отказов, 0 alias, 57 032 ячейки и пустой frontier. Размер старого learned, учтённого корпуса 053 и индекса в сумме 93 009 722 байта до дополнительного дискового резерва. Повторно совпали SHA launch `ba2110b1f29959210da77847bd52dcd17dc4394538393145e34b50ee96236758`, plan, coverage `62d7caa57c212a25e4f653b40b66a70adab4a5487199dfa90c90afb81f9cef15`, inputs `464ae7fb32cf4f054c0f628481efa9bf1cbaaddd3c3322669702c54e002be58b`, artifact manifest `e94e07e199dee0fa6daff0d3349a57dc92978f0429934e36e05c80577598088d`, terminal и публикации. Source commit `65e1635ee4ebb71ef683c72557f5c73c7af41361`.

## D3 / K2 и K3. Нативные условия и применение

Потребитель сверяет класс и уровень, экипировку, эффективные характеристики актёра и NPC, положение, точные навыки и порядок, штатное использование, полосы ресурсов и модель выстрела. Для живого владельца требуется исходный расход с точной подготовкой и остатком в четыре применения на каждом активном канале. Предзаряд, auto-only, неизвестный handler, неверные grade, предмет, цена и непроверенное отклонение запаса получают отказ. Геометрическая близость 052 для 053 не расширяется. Границы HP/MP следуют фактическому sampler. Живые risk guards дополнительно исключают HP ниже 65%.

DB-free 053/054 runner прошёл с настоящими обработчиками на stock facts. Композиции SS/SPS и SS/BSS показали раздельное списание по выбранному каналу. В кейсе class4/level22/item2499/NPC18320 штатная подготовка и базовая атака SS дали 411 HP, запас 12→9 при цене 3, затем заряд снят. Исторический native контроль 053 дал 192 HP для NONE и 410 HP для SS и подтвердил исчерпание последнего заряда. Сопоставление отвергло резерв в 1 и 5 применений, неверный grade, auto-only и предзаряд. Контроль K2 подтверждает штатный расход.

K3 проверял окончательный индекс с одновременно активным FOLLOW 049 в одной изолированной конфигурации. Native chooser использовал реальные изученные навыки и обычный фильтр доступности. Ни одна из четырёх сцен не дала законной смены открытия в ADVISE. Различия между OFF, SHADOW и ADVISE в выборе отсутствовали.

| Ordinal, сцена, запас SS | OFF / SHADOW / ADVISE | Точный результат 053 |
|---|---|---|
| 15, class18/lv9/item1/NPC20468, 4×1 | 56 / 56 / 56 | 50 `STOCK_CHOICE_ABSENT`. Power Shot отсутствует в исходной melee action policy. |
| 0, class0/lv6/item2369/NPC18342, 4×1 | 3 / 3 / 3 | 53 квалифицированных exact lookup, 53 `UTILITY_GAP`. |
| 274, class4/lv21/item69/NPC18348, 4×2 | 0 / 0 / 0 | 45 квалифицированных exact lookup, 45 `SAME_CHOICE`. |
| 17, class0/lv6/item2369/NPC20121, 4×1 | 3 / 3 / 3 | 50 квалифицированных exact lookup, 50 `UTILITY_GAP`. |

Во всех четырёх сценах `PAID_APPLIED=0`, проверка изменённого opening завершилась exit 1. Нативная квитанция K2 подтверждает оплату и HP. Отдельная квитанция изменения открытия по 053 остаётся открытым условием K3. Срез долговременного inventory через PLAY33331 по приоритетному low-level ключу не дал materialized-наблюдений. Фактическая доля обильных резервов неизвестна. Отдельный derived proof lane не запускался.

## D4 / K4. Долговременная совместимость

049 по-прежнему привязан к исходному началу `2026-12-04T21:22:51.992Z` и поколению `c22fe167d789d3487327562f6fc7d0886aa5a22c670e8a8becb6260c984b1676`. Явно закреплённый SHA reviewed manifest связывает конкретный JAR, классы модели, исторический корпус и семантическое доказательство. Старый runtime без нового pin использует штатный строгий путь 052. Изменившиеся `Formulas` и graded Scalar проверены на 48 парных deterministic no-shot прогонах исходных stock сцен 049. Эталонный witness `a3338c5b17ba53c8f3807ee8cf251f6cb03198bedf1e0bd4eb76a2ea7917f15f`.

Reviewed JAR сохранил 423 строки и исходное начало на cold day8. 393 допустимых distance aliases подтверждены, stock capture в 8/12 юнитах совпал, выход из melee range дал отказ. Нативный A/B 049 выбрал skill 3 в OFF и SHADOW, обычный удар в ADVISE. Штатная квитанция seq1/spawn1 зафиксировала 196 HP. Foreign generation, stock, CWD и reload дали отказ. Отдельные контроли подтвердили strict V2 / FOLLOW staging и cold rollback исходного 052 с 054 sibling.

053 имеет собственный content-addressed файл в соседнем `learned/combat-training-054` и отдельный режим `phantom.combat.sim053=SHADOW:<sha>` или `ADVISE:<sha>`. Совместный manifest закреплён SHA `0589a2eb5ba3da666d1cb65a23884bff674dd53242c5b84c06c8a58f51f5c15e`. Checkpoint открывает индекс вне боевого тика один раз. Exact-проекция повторяется непосредственно перед штатным dispatch. Reload отзывает право поколения на dispatch. Предусмотренный путь SIM связывает принятое действие, положительный HP, списание и независимый native shot witness. Раздельные условия при impact сохраняют допуск NATIVE051 и учёт SIM. Отдельная платная квитанция не добавляется в V2 basic calibration. Сфера наблюдения существующих seams исключает смертельный обычный удар и критический skill impact. Для 049 сохраняется путь незаряженной сцены, расхождение двух квалифицированных источников в ADVISE ведёт к штатному действию.

## D5 / K5 и K6. Сборка и Bartz

Temurin 25.0.4.1+1, Ant 1.10.17. `ant -f <shadow>/build.xml jar compile-tests combat-trainer` прошёл с exit 0, OwnerProfileVerifier подтвердил 38 правил. `jar --validate` для кандидатного GameServer.jar вернул 0. SHA JAR `2be2d2e1d83a80da7b33733cba6a69c1b8c95352bd94630204417a103e10eece`, whole game code `e4255b52edd6549e9cd36032740f93d370677c12370a30e2ae1d14f2f92549fd`. Исторические классы модели 049 `3fa4854cd0409bf4d0607ad33bc6e0352302c885a18e290b630e33fb9243ebf7`, классы кандидата `47703eacf842ca227bccf6553ba4c3362a45d082686e19e30f5c611d023f5ed2`.

Focused DB-free проверки `CombatTraining053Checks`, `PhantomShotSimIndex054Checks`, `PhantomPaidSimAdvisor054Checks`, `PhantomSimCompatibility054Checks` и native049/cold прошли с exit 0. Финальный `PhantomPickup109Checks native051` вернул exit 0 и 20 native receipts. Для 1177:5 OFF stock prior и SHADOW дали 113,659, NATIVE применил 114,404. Промежуточный 051 прогон квалифицировал 64 запроса, но сводное нативное отклонение не преодолело существующий порог 0,5% для смены прогноза. Повтор на reviewed JAR с чистой фикстурой подтвердил штатный эффект. Для двух файлов пользовательского WIP восстановление baseline выполнялось только в shadow и сверялось по Git blob SHA. DB-backed `ant verify` отсутствовал в матрице запуска.

После terminal read-only STATUS и census в 22:28 EET подтвердили прежние GS 25924, LS 26812, SQL PLAY 19068 с UTC ticks 639320775902546959, heap12g, 203 Geo, 5 000 READY, 24 INCONSISTENT, 200 durable shop owners и профиль 7. Наблюдение до terminal показало 128 ordinary и 31 из 32 запрошенных scouts при cap160. Снова совпали 17 защищённых SHA. K6 BLOCKED_BY_K3. Рабочий GS продолжил 052 с JAR `ef0ef9e865ff6685ccff3e17fde71552eade41a35effce2a9b85ca9da0180dda` и BUILD_INFO `97f95af6922af8d9f4992a04ec3962345f5b6f21c35693d994d325ab409d3b82`. Финальный readback V2 ACTIVE, прежняя lineage, V1 rev2934, NATIVE receipts 493. 053 завершён и writer отсутствует. Продуктовое наблюдение применения 054 в Bartz имеет статус NOT_RUN. Новый rollback backup не создавался.

## D6 / K7. Scope, Git и уборка

Scope объединяет три связанные части 054. В production меняются боевые владельцы `PhantomTacticalDecision`, `PhantomNativeCombatAdvisor`, `PhantomCombatKnowledgeShadow`, `PhantomCombatExperience`, нативные seams `PlayerNativeEvidence`/ `Skill`, совместимость `PhantomSimCompatibility052`, факты `PhantomCombatScalarTraining` и новые `PhantomPaidCombatProjection`, `PhantomPaidSimAdvisor`, `PhantomShotSimIndex`. Tool side меняются `CombatTraining053Course`, `PhantomShotAwareCombatTraining`, добавляется `CombatTraining054Export`. Focused checks идут через `CombatTraining053Checks`, `PhantomShotSimIndex054Checks`, `PhantomPaidSimAdvisor054Checks`, `PhantomSimCompatibility054Checks`, `PhantomPickup109Checks`, `PhantomMatchedNative049Checks` и `PhantomPaidSimNative054Checks`.

Read-first включал правила корня и High Five, пакет и SOURCE_MAP 054, актуальный status, контракты workflow/delivery/owner, отчёты 051–053, исходный набор из 12 владельцев. Адресно дополнены `CombatTrainingCourseLedger` для цепочки, `StockCombatTrainingCapture` для рецепта, `Skill` для чистой проверки условий, `PlayerNativeEvidence` и `Creature` для момента оплаты и квитанции, `AutoPlayTaskManager` и `AutoUseTaskManager` для dispatch. Локальные аналоги — ledger и рендер 053, immutable FOLLOW 052 и непосредственный native witness 051.

Код опубликован в `b91251a58363c29170d1ca9f4bad45301fb98eed`. `git diff-tree --no-commit-id --name-only -r <codeCommit>` совпал с allowlist из 21 исходного и тестового пути выше. `git push origin HEAD:refs/heads/feature/phantom-world` и отдельный `git ls-remote --exit-code origin refs/heads/feature/phantom-world` вернули этот SHA. Отчёт публикуется отдельным коммитом с такой же проверкой.

Для разрешённой проверки использованы `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/heads/feature/phantom-world refs/remotes/origin/feature/phantom-world` и адресные варианты `rev-parse`, `git status --short --branch` и scoped варианты `git status --short --untracked-files=no|all -- <пути>`, `git worktree list`, `git ls-tree -r [--name-only] <baseline> -- <пути>`, `git merge-base --is-ancestor <baseline> <ref>`, `git fetch origin`, `git diff -- <пути>`, `git -c core.whitespace=cr-at-eol diff --no-color -R -- <два WIP Java-пути>` для восстановления только в shadow и адресный diff классов 052→053. `git -c core.whitespace=cr-at-eol diff [--cached] --check -- <пути>` проверил пробелы. Публикация использовала `git add -- <allowlist>`, `git commit --only -m <subject> -- <allowlist>` и приведённые выше `diff-tree`, `push` и `ls-remote`. Одна диагностическая команда `git --version` прочитала версию клиента.

Проверка mojibake-маркеров в изменённых файлах выполнена, совпадений 0.

Проверка escaped Cyrillic и XML escaped Cyrillic в изменённых файлах выполнена, совпадений 0.

В `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/` удалён только принадлежащий задаче `handoff-01`, 366 778 212 байт. В `handoff-evidence` оставлено 14 289 173 байта для повторной приёмки. Это `GameServer.jar`, индекс, совместный reviewed manifest, `export054-evidence.txt`, `native054-evidence.txt`, `SHA256SUMS.txt` и маркер владения. Сверка SHA повторена после уборки. Активных тестовых процессов и cleanup-блокеров нет. Временные stage-копии исходного stock и старого корпуса были ограничены DB-free проверками и удалены вместе с run. Файлы живых корпусов 049/053, NATIVE/V1/V2 и WIP сохранили границу владения.

К подготовке отчёта Goal учёл около 43 минут и 1 088 610 токенов. Ориентир 400 тыс. превышен: параллельные независимые проверки источника, нативной проекции и совместимости, повторные полные изолированные Ant-компиляции после адресных изменений и независимое ревью отразились на суммарном учёте. Полный курс 053 прошёл единственным исходным запуском. 055 не начинался.

## Продолжение K3. Точный список доступных умений

На предыдущем проверенном JAR два прогона штатного выбора по 64 строкам терминального индекса дали 3 934 точных квалифицированных совпадения и 0 выбранных SIM-открытий. Из них 2 095 совпали со штатным выбором, 1 839 отклонил utility gate. Отдельная диагностика с реальной проверкой условий на первых 64 строках сократила `POLICY_MISMATCH` с 1 535 до 0. В диагностике utility по-прежнему отклонил 1 969 квалифицированных альтернатив, 1 599 дали то же действие.

Исправление учитывает только доказанный отказ штатного условия экипировки. `Skill.blockedByStockEquipment` проверяет применимый нативный предикат по фактически надетым предметам. `PhantomTacticalDecision` исключает такие умения из сравнения с закрытым контекстом 053. Неизвестное или динамическое условие сохраняет конкурента в списке, а если штатный chooser сам выдал действие, которого нет в исходной политике 053, результатом остаётся отказ. Порог utility и штатный baseline продолжают действовать.

На тех же 64 строках новый JAR со штатным фильтром дал `POLICY_MISMATCH=0` и 3 239 точных квалифицированных совпадений против прежних 1 712. 320 отказов `STOCK_CHOICE_ABSENT` сохранились. Два дополнительных набора по 64 строки, с другими точными уровнями, оружием и ресурсами, дали ещё 1 913 квалифицированных совпадений. Итого на новом JAR 5 152 квалифицированных совпадения, 2 237 `SAME_CHOICE`, 2 915 `UTILITY_GAP`, `SELECTED=0` и `PAID_APPLIED=0`. Это отбор прочитанных строк закрытого курса через штатный chooser, без dispatch, повторного обучения или ручной подмены результатов. K3 сохраняет статус PARTIAL, K6 закрыт.

## Продолжение K2, K4 и K5. Проверка кандидата

Regression `CombatTraining053Checks` на реальном бойце подтверждает, что Power Shot с мечом невозможен, а Power Strike сохраняется. RED на старых байтах JAR подтвердил отсутствие нового stock-предиката. GREEN на новом JAR подтвердил условия, раздельную оплату SS/SPS и SS/BSS и реальный обычный удар SS на 384 HP со списанием 12→9. `ant jar compile-tests combat-trainer`, `jar --validate` и focused codec/advisor/stock tests прошли с exit 0. `049_PARITY` подтвердил 48 сравнений с прежним witness. Cold day8 на кандидате и на исходном JAR 052 подтвердил 423 строки, исходное время и 393 distance aliases при наличии того же индекса 053 в соседнем каталоге.

SHA нового JAR `bf5dd23bf4b53464a7d217b697fcbd8372e978c6483ddc3d17d18e9a2cb5aa17`, game-code SHA `14a7544dd3784d693cd02fc04f31252db8198b46c985e15a728939e6ac073a04`, reviewed manifest `b3103ba23c6cbf20e29903f0b055f584697d8201839a200b1caa33fb975b93b9`. Play-сервер и штатный запуск 053 оставались вне изолированной проверки.

Нативный A/B 049 на новом JAR прошёл с exit 0. OFF и SHADOW выбрали skill 3, ADVISE изменил открытие на обычный удар. `seq1/spawn1` подтвердили 161 HP. Два запуска `native051` на этом JAR дали по 18 реальных квитанций, 64 квалифицированных попадания в выборку и 0 применений поправки. Оба завершились exit 1 на проверке изменившегося прогноза BSS для 1177, который остался в пределах штатного deadband 0,5%. Эффект NATIVE051 на новых байтах в этом контроле остаётся неподтверждённым. Порог и данные теста сохранялись. Последний readback Bartz показал исходный GS 25924, 423 строки 049, 493 NATIVE receipts, V1 rev2934, прежнюю lineage и совпадение 17 защищённых SHA.

## Продолжение K7. Публикация и артефакты

Продолжение ограничено `Skill.java`, `PhantomTacticalDecision.java`, `CombatTraining053Checks.java` и этим отчётом. Проверки дерева использовали `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git status --short -- <три файла кода>`, `git diff -- <три файла кода>`, `git ls-tree -r [--name-only] <HEAD> -- <точные входы shadow>` и `git -c core.whitespace=cr-at-eol diff --no-color -R -- <два WIP Java-файла>` только для восстановления байтов в shadow. Сверка ветки и публикация используют `git fetch origin`, `git merge-base --is-ancestor 57bf242a41df0bdbf93a9bb46667203e09c147f2 refs/remotes/origin/feature/phantom-world`, `git add -- <четыре пути>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <четыре пути>`, `git commit --only -m "phantom(054): exclude equipment-blocked contenders" -- <четыре пути>`, `git diff-tree --no-commit-id --name-only -r <commit>`, `git push origin HEAD:refs/heads/feature/phantom-world` и отдельный `git ls-remote --exit-code origin refs/heads/feature/phantom-world`.

Mojibake-маркеры на четырёх путях продолжения проверены, совпадений 0.

Escaped Cyrillic и XML escaped Cyrillic на четырёх путях продолжения проверены, совпадений 0.

Удалён собственный `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/k3-cont-01`, 277 861 125 байт. В соседнем `handoff-policy-evidence` оставлен 14 291 219 байт. Сохранены JAR, индекс, новый reviewed manifest, `k3-selection.txt`, `focused-checks.txt`, `SHA256SUMS.txt` и маркер владения. Эти файлы нужны для повторной приёмки на новых байтах. Предыдущий каталог `handoff-evidence` хранит исходную точку сравнения. Активных тестовых процессов, новых backup и блокеров уборки нет. На момент записи продолжения общий учёт Goal составлял около 65 минут и 1 211 320 токенов. Дополнительный расход связан с адресной диагностикой, пересборкой и повторной проверкой нового JAR, без повторного курса.

## K5. NATIVE051 по сохранённым квитанциям

Уточнена проверка в `PhantomNativeShot051Fixture.java` и `PhantomNativeShot051Checks.java`. После штатного STORE фикстура читает ожидаемый множитель из точной холодной строки BSS и проверяет, что живой горячий поиск действительно квалифицировал эту строку. Проверка требует применить поправку при отклонении от 0,5% и сохранить исходный прогноз ниже порога. После A/B она сверяет V1 и V2, разделение NONE/SPS/BSS и идемпотентность квитанции. Правка относится к тестам, SHA проверяемого JAR `bf5dd23bf4b53464a7d217b697fcbd8372e978c6483ddc3d17d18e9a2cb5aa17`.

Компиляция штатного launcher с его зависимостями через `javac -proc:none --release 25 -encoding UTF-8 -sourcepath <test/java>` и `PhantomPickup109Checks native051 <owned-scratch>` дали exit 0. Для 1177:5 OFF с BSS и SHADOW дали 113,659. NATIVE применил 112,700 при коэффициенте 0,99156509. Холодное чтение подтвердило 20 реальных квитанций, 16 эпизодов в точной строке BSS, один отклонённый дубликат и ноль дисковых чтений в 10 000 горячих запросах. Это закрывает повторную проверку NATIVE051 на том же JAR, где ранее проверены Ant, 052 и cold rollback. Первый прямой `javac` по всему рабочему дереву завершился exit 1 из-за `HikariCP-*-sources.jar` и несовпадения пользовательского PvP-теста с опубликованным API JAR. Итоговая узкая команда использовала штатную цепочку зависимостей launcher.

## K3. Полный перебор подходящих строк по заданным ресурсам

Из 855 платных строк исходного индекса проверены все 508 строк верхнего диапазона HP, включая 67 с одновременными режимами SS и SPS/BSS. Остальные 347 строк относятся к HP ниже 50%, при котором штатный допуск требует минимум 65%. В изолированном stock испытаны исходные класс, уровень, оружие, NPC, дистанция и точный запас четырёх применений на канал. HP составлял 85%, для MP проверены доли 0,16/0,32/0,48 либо 0,52/0,72/0,92 в соответствующем исходном диапазоне. Stock из 2 694 файлов сверялся по SHA. Перед зачётными сериями штатный checkpoint подтвердил оба поколения. Первый холодный прогон исключён из итогов, поскольку его запросы пришли до загрузки 053.

Две зачётные серии `K3Selection054` через существующий DB-free launcher завершились exit 0, без dispatch. На проверенном индексе и совместном FOLLOW зарегистрировано 1 526 запросов, 420 точных допусков, 219 `SAME_CHOICE`, 201 `UTILITY_GAP`, 51 `STOCK_CHOICE_ABSENT`, 932 `RISK`, 81 `PROJECTION_REFUSED`, 16 `BUDGET` и 26 `INELIGIBLE_OPENING`. `POLICY_MISMATCH`, `CONFLICT`, `SELECTED` и `PAID_APPLIED` равны нулю. Это покрывает все подходящие строки при указанных ресурсах. Положительной квитанции смены открытия по 053 нет, поэтому K3 остаётся `PARTIAL`. K2 уже подтверждён фактическим платным уроном и списанием.

## K6. Повторный readback Bartz

Read-only проверка 053 подтвердила `COURSE_COMPLETE`, 7 769/7 769 и отсутствие живого worker. Bartz показал GS 25924, V2 `ACTIVE`, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, V1 rev2934, 493 NATIVE receipts и 423 строки FOLLOW 049. SHA установленного JAR и BUILD_INFO совпали с указанными выше SHA 052. Из-за K3 результат K6 остаётся `BLOCKED_BY_K3`. GS-only deploy и ручная приёмка 054 в Bartz имеют статус `NOT_RUN`. Backup для замены GS не создавался.

## K7. Публикация проверки и уборка

Scope состоит из двух файлов тестов NATIVE051 и этого отчёта. Git использован для разрешённой сверки ветки и точной публикации. Выполнены `git fetch origin`, `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git merge-base --is-ancestor 57bf242a41df0bdbf93a9bb46667203e09c147f2 HEAD`, `git diff -- <три пути>`, `git add -- <три пути>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <три пути>`, `git commit --only -m "test(phantom054): verify native shot forecast against persisted receipts" -- <три пути>`, `git diff-tree --no-commit-id --name-only -r HEAD`, `git push origin HEAD:refs/heads/feature/phantom-world` и независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world`.

Mojibake-маркеры в трёх изменённых файлах проверены, совпадений 0.

Escaped Cyrillic и XML escaped Cyrillic в трёх изменённых файлах проверены, совпадений 0.

Удалён собственный `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/k3-cont-02`, 135 027 605 байт. Перед удалением проверены четыре writer locks, процессы, маркер и путь. В `handoff-policy-evidence` оставлено 14 293 905 байт. Дополнение `k3-native051-audit.txt` размером 2 596 байт с SHA `b9d5c5c6a4ab43191d96db3ccdcdb3a3d34d24e8c44a175646382cbb4346a22a` хранит квитанции NATIVE051 и счётчики обеих зачётных серий для приёмки. Активных тестовых процессов и cleanup-блокеров нет. На 23:11 EET общий учёт Goal составлял 80 минут 30 секунд и 1 343 572 токена.

## D1. Спрос и сохранённый запас Bartz

Из 70 ключей demand-сэмплера 049 ровно 27 совпали с платными строками 053 по классу, уровню, оружию, NPC и полосам HP/MP. На них приходится 206 сэмплов, из которых 156 по 16 ключам имеют признак `AUTO_SHOTS`. Это признак из штатного пути 049, без сведений о количестве и состоянии заряда конкретного оружия.

Два ограниченных среза через механизм `BartzNightCensus` завершились exit 0 на `PLAY 127.0.0.1:33331`, schema `l2jmobiush5_phantom_test_131`, с проверкой хеша JDBC-конфигурации, PID/старта SQL, datadir и `WITH CONSISTENT SNAPSHOT, READ ONLY`. Для 266 точных троек класс/уровень/надетое оружие и подходящих исходных предметов срез в 21:22:46 UTC дал 0 совпадений с сохранённым `online=1`. Срез в 21:23:30 UTC дал 822 материализованных профиля с теми же тройками и 408 анонимных групп inventory. В пересечении с ключами `AUTO_SHOTS` есть 355 наблюдений «профиль–предмет» с исходным видом боеприпасов. Из них 230 наблюдений SS и 124 магических превышают четыре применения, одно магическое совпало с четырьмя. Эти значения характеризуют сохранённый запас. Живой owner, текущее оружие и флаги заряда требуют отдельной проверки при выборе и dispatch.

## D3 / K2. Ограниченная проверка насыщенного SS

Выбраны 12 приоритетных одноканальных SS-строк по совпавшему спросу и наблюдаемым запасам от 32 применений. Свидетель 053 на каждой строке сверён по каноническому механическому контексту, штатным действиям и их рангам. В `PhantomCombatScalarTraining` перед каждым `actions.add` возможен один `begin`, а весь rollout ограничен 32 действиями и 30 секундами. Одноканальный `PaidDamage.begin` резервирует не больше одного SS на действие. Это обосновывает эквивалентность 32 и более применений внутри данной модели при исходно пустом флаге заряда.

`BoundedReserve054` скомпилирован JDK25 и запущен один раз с исходным stock в DB-free scratch. Он переиспользовал парные seed, реализацию `round` и пороги `CombatTrainingRace` из 053. Фактический итог 768 парных блоков, 768 с платным попаданием, 12 `PREFERRED`, 0 изменившихся предпочтений. Холодное чтение подтвердило 12 уникальных строк, связь с исходными frame/witness, ограничение числа блоков и SHA `a3ea5035e10e7f48f59dfab6647cbd25cebf7a998208ff183a5ad639b99c3a10`. Отдельное доказательство закрыто в `saturated-ss-terminal.tsv`. Его область применения ограничена моделью насыщенного SS, которая начинает с пустым зарядом и расходует ресурс в `begin`.

Контроль `CombatTraining053Checks <owned-root>` на JAR `bf5dd23bf4b53464a7d217b697fcbd8372e978c6483ddc3d17d18e9a2cb5aa17` завершился exit 0. Class 4/level 22/weapon 2499/NPC 18320, SS 1463 с ценой 3. При подготовке владельцем удар дал 383 HP, запас 12→9, заряд снят. При активном авто-SS удар дал 403 HP, запас 96→90, заряд остался. Дополнительное штатное пополнение после удара меняет расход и состояние оружия. Для `AUTO_SHOTS` и предзаряда требуется собственное доказательство начальных флагов, оплаты и перехода. Публикация и JAR для K3 остаются с ранее аттестованной политикой точных четырёх применений.

## K3. Повтор после освобождения объектов мира

Предварительный экран выявил загрязнение тестовой серии. После 95 сцен оставшиеся в регионе тестовые персонажи упирались в штатный предел обзора 96 объектов. Сцену теперь освобождает тот же порядок, что в native049. В диагностической копии с выключенным SIM все 508 сцен стали наблюдаемы. В 489 не нашлось пары исходных действий, допускающей предпочтение 053 в штатном пороге; в 19 проверены 1 972 комбинации HP и MP по ценам действий и границе 35% MP, без кандидата для зачётного A/B.

Отдельная серия на подписанном JAR с обеими проверенными публикациями прошла все 508 строк. Для низкой полосы MP использованы доли 0,16/0,349/0,351/0,49, для высокой 0,501/0,72/0,98. HP составлял 85% или 98% в пределах штатного допуска. На 1 776 запросах получены 1 042 точных допуска, 502 `SAME_CHOICE`, 540 `UTILITY_GAP`, 608 `PROJECTION_REFUSED`, 89 `STOCK_CHOICE_ABSENT`, 27 `INELIGIBLE_OPENING`, 10 `BUDGET`, а `RISK`, `POLICY_MISMATCH`, `SELECTED` и `PAID_APPLIED` равны нулю. Это измерение заменяет серию с накоплением тестовых объектов. Нативный K2 подтверждён, положительной квитанции смены открытия по 053 для K3 нет.

## K6 и K7. Гейт, scope и уборка

Readback подтвердил `COURSE_COMPLETE` 7 769/7 769 без writer, GS 25924, V2 `ACTIVE`, прежние 423 строки FOLLOW 049, 493 NATIVE receipts и V1 rev2934. K3 остаётся `PARTIAL`, K6 `BLOCKED_BY_K3`. Единственная замена GS и наблюдение нового поколения на Bartz имеют статус `NOT_RUN`. Backup для замены GS не создавался.

Scope этого продолжения состоит из одного отчёта. Git использован для сверки и публикации через `git fetch origin`, `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git merge-base --is-ancestor 57bf242a41df0bdbf93a9bb46667203e09c147f2 HEAD`, `git -c core.whitespace=cr-at-eol diff --check -- <отчёт>`, `git add -- <отчёт>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <отчёт>`, `git commit --only -m "docs(phantom054): record saturated reserve and native auto evidence" -- <отчёт>`, `git diff-tree --no-commit-id --name-only -r HEAD`, `git push origin HEAD:refs/heads/feature/phantom-world` и отдельный `git ls-remote --exit-code origin refs/heads/feature/phantom-world`.

Mojibake-маркеры в изменённом отчёте проверены, совпадений 0.

Escaped Cyrillic и XML escaped Cyrillic в изменённом отчёте проверены, совпадений 0.

Удалён собственный `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/k3-fence-01`, 138 392 693 байта, после проверки трёх закрытых writer locks и отсутствия процессов. В `handoff-policy-evidence` оставлено 14 312 707 байт. Новые компактные материалы для приёмки: `k3-fence-and-auto.txt`, `transfer-input.tsv`, `saturated-ss-terminal.tsv` и `reserve054-materialized.json`. Активных тестовых процессов и cleanup-блокеров нет. На 23:30 EET общий учёт Goal составлял 99 минут 36 секунд и 1 483 017 токенов. Дополнительное время ушло на проверку загрязнения стенда, точный защищённый срез спроса и отдельную нативную проверку оплаты авто-SS.

## K3. Проверка действующей истории NATIVE

В Bartz подтверждены `NATIVE shotAware`, V1 rev2934 и V2 rev291 с 493 квитанциями и lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`. В изолированную среду считаны 20 файлов V1 и packed V2 объёмом 1 112 525 байт. Ревизии, список файлов и SHA до и после чтения совпали. Штатное открытие runtime-копии отказало из-за отсутствия writer control. Чтение содержимого живого `writer.lock` отказано действующей блокировкой Windows.

Независимое чтение копии через штатные `PhantomCombatKnowledgeManifest` и `PhantomCombatKnowledgeRun` скомпилировано на JDK25 против `bf5dd23bf4b53464a7d217b697fcbd8372e978c6483ddc3d17d18e9a2cb5aa17` и завершилось exit 0. Проверены manifest, целостность активных run, lineage и все 493 квитанции. В V2 rev291 найден один нормализованный ключ прогноза одиночного боя. Ни один такой ключ не проходит штатный `supportsNativeDecision`. Совпадений с 102 группами «умение–ранг–определение» доступных платных строк 053 среди квалифицированных ключей нет.

Отдельный DB-free прогон подписанного JAR взял действующий V1 rev2934 и штатный fallback NATIVE со свежим тестовым V2. Проверены обе публикации и все 508 платных строк верхней полосы HP. 1 775 обращений дали 1 048 точных допусков 053, 506 `SAME_CHOICE`, 542 `UTILITY_GAP`, 91 `STOCK_CHOICE_ABSENT`, 602 `PROJECTION_REFUSED`, 27 `INELIGIBLE_OPENING`, 7 `BUDGET` и 0 `RISK`. `SELECTED` и `PAID_APPLIED` равны нулю. Кэш в этом прогоне отклонил 2 261 из 2 527 запросов NATIVE по лимиту. Покрытие исходного V2 подтверждено отдельно холодным чтением всех актуальных run. Эта серия проверяет фактический V1 и fallback, без утверждения о запуске клона живого V2.

## K6. Итог допуска

У 053 естественный `COURSE_COMPLETE`, 7 769/7 769, worker завершён, SHA terminal совпадает с исходным. Сверены прежние процессы GS 25924, LS 26812 и PLAY 33331/19068 с прежними временами старта и слушателями. JAR и BUILD_INFO Bartz подтверждены на прежних SHA 052. V2 `ACTIVE`, 423 строки FOLLOW 049, 493 NATIVE receipts и V1 rev2934 подтвердились повторно.

K3 остаётся `PARTIAL`, K6 `BLOCKED_BY_K3`. Действующий порог выбора выдержан в сериях с чистым стендом и фактическим V1. Ограниченное доказательство насыщенного SS завершено с теми же предпочтениями, активное авто-SS показало отдельный переход заряда и оплаты. Для открытия K6 нужен новый квалифицированный источник или отдельное доказательство другого нативного режима с законной сменой открытия и положительной платной квитанцией. GS-only deploy и наблюдение 054 на Bartz имеют статус `NOT_RUN`.

## K7. Scope и очистка снимка

Scope состоит из одного отчёта. Git использован для сверки и публикации через `git fetch origin`, `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git merge-base --is-ancestor 57bf242a41df0bdbf93a9bb46667203e09c147f2 HEAD`, `git -c core.whitespace=cr-at-eol diff --check -- <отчёт>`, `git add -- <отчёт>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <отчёт>`, `git commit --only -m "docs(phantom054): close native history audit for K3" -- <отчёт>`, `git diff-tree --no-commit-id --name-only -r HEAD`, `git push origin HEAD:refs/heads/feature/phantom-world` и отдельный `git ls-remote --exit-code origin refs/heads/feature/phantom-world`.

Mojibake-маркеры в изменённом отчёте проверены, совпадений 0.

Escaped Cyrillic и XML escaped Cyrillic в изменённом отчёте проверены, совпадений 0.

Удалён собственный `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/k3-native-state-01`, 136 473 788 байт, включая временный снимок текущего V1/V2. Проверены один закрытый writer lock и отсутствие тестовых процессов. В `handoff-policy-evidence` оставлено 14 314 522 байта. Анонимная сводка `native-state-054-audit.txt` занимает 1 721 байт и имеет SHA `550079cd2079eff5b63b6a287e32e949a29ea1a48e6b57b2f9fe885a63aca324`. Новый аварийный backup не создавался. Блокеров уборки нет. На 23:42 EET общий учёт Goal составлял 111 минут 39 секунд и 1 564 494 токена.

## D3 / K3. Уточнённая политика допуска 053

В `PhantomTacticalDecision` квалифицированный `PREFERRED` из точного 053-контекста проходит отдельную ветку допуска. Она проверяет нативную готовность, MP и выживание с запасом 18% HP на время нативного действия. В прогноз расходов HP входят верхняя оценка текущей угрозы, возможный ответ основной цели после открытия и ожидаемый всплеск урона. Перед dispatch заново проверяются угроза, запас HP, условия действия, точная проекция, количество зарядов и поколение. `SAME_CHOICE` квалифицируется без подмены действия. Ветка 049 сохраняет `MAX_EXPLORATION_GAP`, а `PhantomTacticalCombat` сохранён с прежним отпечатком. NATIVE051 по-прежнему отдельно квалифицирует нативные квитанции. Исходные курс 053, индекс и доказательство no-shot 049 переиспользованы.

Красный контроль на NPC 20121 с исходным JAR дал 59 точных совпадений и 59 `UTILITY_GAP`, OFF, SHADOW и ADVISE выбрали Power Strike 3. На новом Ant JAR при class0/level6/weapon2369, расстоянии 8 и низкой полосе MP, OFF и SHADOW снова выбрали 3, ADVISE выбрал обычную атаку 0. Ровно одна квитанция `APPLIED` и `PAID_APPLIED` зафиксировала 38 HP и SS 1835 `4→3`. Источник ordinal 17, свидетель `d9f5b8563c32eac34dd4d62b86afaf85ea149adb505e27ce5fa1044c71fc1270`. Изменение запаса, изменение полного HP цели и отзыв поколения остановили dispatch. Квитанция подтверждает исполнение и оплату конкретного открытия.

На NPC 18342 проверены две исходные полосы MP, без атаки. При низкой ADVISE выбрал исходный action 0. При высокой штатный action 3 подтвердил исходный `PREFERRED` как `SAME_CHOICE`. Другие сцены в этой серии не перебирались. Активное авто-SS и допуск обильного запаса остаются отдельными задачами по уже сохранённым измерениям оплаты, заряда и насыщенного резерва.

## K5. Финальный кандидат

`ant jar compile-tests combat-trainer` и `jar --validate` завершились успешно на JDK25. Пройдены focused проверки 049/053, холодный FOLLOW 049 с 423 строками и 393 совпадениями на другой допустимой дистанции, а также NATIVE051 с 20 реальными квитанциями, 16 BSS и одним отклонённым дубликатом. NATIVE применил 112,811 при исходном прогнозе 113,659. В изолированных нативных тестах фоновый обработчик напечатал отказ доступа к неинициализированному JDBC; fixture осталась DB-free и завершилась с exit 0. Кандидат `3eb573e9f067b5b559b59afe12b73200b604fbd3932827943e03c7182e25b22e`, game-code `c175bb78a3f73ef4300b023454a6635b66f8b10308008d5a3bf6b7f2210ea4b2`, reviewed pin `e638e226889830383f7332ba882ab78fbc52861dfca582048be8a2686c016638`. Исторические отпечатки обеих моделей совпали с прежним reviewed manifest. Коммит двух исходных файлов `a760189263e52be23b0fd0d577ef8e66556e59ae`.

## K6. Инцидент сборки и состояние восстановления

При двух Ant-сборках я передал в `-Dlibs` путь к действующим зависимостям Bartz. Тот же параметр используется целевой задачей `jar` как назначение копирования результатов. Ant перезаписал на диске `GameServer.jar` и `LoginServer.jar`; последняя запись в 00:02:54 EET 6 декабря. После обнаружения переключение K6 остановлено. Прежние PIDs 25924/26812/19068 и времена старта сохранились, слушатели 7777, 2106/9014 и PLAY 33331 активны. V2 прежнего GS по-прежнему публикует `ACTIVE`, FOLLOW 049 `VERIFIED`, 493 NATIVE receipts и V1 rev2934. Это состояние работающих процессов, дисковые pins сейчас расходятся с `BUILD_INFO`.

| Путь | Ожидаемый предыдущий SHA-256 | SHA-256 на диске после ошибки |
|---|---|---|
| `dist/libs/GameServer.jar` | `ef0ef9e865ff6685ccff3e17fde71552eade41a35effce2a9b85ca9da0180dda` | `3eb573e9f067b5b559b59afe12b73200b604fbd3932827943e03c7182e25b22e` |
| `dist/libs/LoginServer.jar` | `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501` | `4d4698e1542f1a97f1cdf6105a8114cb3c70f7060e6a727b172dcd65f05c0e5b` |

Точная прежняя копия LS найдена и проверена в `D:/Backups/PhantomWorld/PHANTOM-SUSTAINABLE-POPULATION-PROGRESSION-027/g027-r01/LoginServer.jar`. Windows отказала в атомарной замене открытого файла. Автоматическая проверка разрешений отклонила перезапись открытого JAR на месте из-за риска частично записать файл. Команда записи не выполнилась. Для восстановления LS требуется отдельно согласованная штатная остановка. Поддерживаемый GS-only launcher не выполняет её.

Точного прежнего GS SHA не найдено в проверенных локальных копиях. Восстановительная сборка из `1e7771d3703f3d6b32c495f070ff230f2641fde3` создана в shadow с отдельным каталогом зависимостей и проверена по записанным отпечаткам `611eaec74473f9d2166c11663506227128ce6b3ed5cca4f11720bfd2a9d5618e` и `cb0bd1f8ea969c1af68c7e06d871d92709906c71093235a6de4b9e9be8e5cb4d`. Совпали проверяемые runtime-классы и полный отпечаток игровых классов. Холодное открытие реального FOLLOW 049 на восьмой день с индексом 053 рядом прошло. Байтовый SHA восстановительного JAR `23052c5a17ae2c18e6dd8c09311236117a5396147dc2c193fb8591b4ae4a0544` отличается от прежнего. Его использование требует явного решения владельца. `STOPGS`, `STARTGS` и естественное наблюдение 054 имеют статус `NOT_RUN`. Точный исходный backup 052 для этого перехода отсутствует.

## K7. Scope, публикация и уборка уточнения

Опубликованы два проверенных Java-файла и этот отчёт. Для read-only сверки использованы `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git status --short -- <адресные пути>`, `git ls-tree -r --name-only HEAD -- <входы shadow>`, `git ls-tree -r <revision> -- <восстанавливаемые Java-файлы>`, `git diff --name-status <052> HEAD -- <java>`, `git -c core.whitespace=cr-at-eol diff --no-color -R <052> -- <точные файлы>` и проверка `git merge-base --is-ancestor` исходного baseline. Публикация использует `git fetch origin`, `git add -- <точные пути>`, `git -c core.whitespace=cr-at-eol diff [--cached] --check -- <точные пути>`, два `git commit --only` для кода и отчёта, `git diff-tree --no-commit-id --name-only -r HEAD`, обычный `git push origin HEAD:refs/heads/feature/phantom-world` и независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world`.

Mojibake-маркеры в трёх изменённых файлах проверены, совпадений 0.

Escaped Cyrillic и XML escaped Cyrillic в трёх изменённых файлах проверены, совпадений 0.

Удалён только `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054/k3-policy-01`, 278 872 233 байта, после сверки пяти writer locks, канонического пути и отсутствия тестовых процессов. В `policy-evidence` оставлено 27 913 225 байт. Это проверенный кандидат 054, восстановительная сборка 052 и компактные доказательства для принятия решения владельцем. Блокеров уборки нет. На последней проверке Goal накопил 8 373 секунды и 2 270 090 токенов. Дополнительная работа включает проверку изменённой политики и устранение последствий ошибки сборки. 055 не начинался.

## K6. Восстановление и поставка Bartz 6 декабря 2026

Владелец штатно остановил LS, вернул точный LoginServer.jar, сохранил дамп Bartz и знания, затем аварийно завершил прежний GS 25924. Приёмка возобновилась с обеими Java-службами остановленными. MariaDB PLAY продолжала слушать `127.0.0.1:33331`, PID 19068, старт UTC ticks `639320775902546959`. От аварийно остановленного GS нет новой квитанции штатного STORE. Восстановление использовало последнее состояние на диске.

Создан окончательный холодный checkpoint в `D:/Backups/PhantomWorld/INCIDENT-054-20261206-005238/final-checkpoint`. При удержании операторского, V2 и двух 053 locks сверены SHA-256 14 416 файлов знаний на 141 293 672 байта. `knowledge.tsv` связывает существующие копии до остановки и 19 новых или изменившихся файлов на 3 803 159 байт. SHA манифеста `55334ebe806c2eb285d2f017ae9049f7b16781e528297e402caf27ae63efda08`. SHA сохранённого `Bartz.sql` — `9f426ba223ba9cc0ea8e1ccc097a0fcf4e80c69ecaf425897af2527042fc1516`. Импорт дампа не выполнялся. Там же лежит одна утверждённая владельцем точка отката программы с SHA-инвентарём и `RESTORE.md`. Её GS 052 имеет SHA `23052c5a17ae2c18e6dd8c09311236117a5396147dc2c193fb8591b4ae4a0544` и ранее прошёл холодную проверку реального FOLLOW 049. BUILD_INFO отката указывает на SHA восстановительной сборки.

В `policy-evidence` совпали семь SHA. `jar --validate` вернул 0 для кандидата 054, сборки отката 052 и восстановленного LoginServer.jar. Установленный GameServer.jar уже побайтно совпадал с кандидатом 054. Сохранён этот файл с SHA `3eb573e9f067b5b559b59afe12b73200b604fbd3932827943e03c7182e25b22e` и кодом `a760189263e52be23b0fd0d577ef8e66556e59ae`. SHA LS `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501` подтвердил восстановление владельцем. `BartzCombatTraining053.ps1 Status` вернул 0, `COURSE_COMPLETE`, `alive=false` и 57 032 закрытые ячейки. SHA terminal и publication совпали с reviewed manifest. Сборка и K3 повторно не запускались.

В рабочую `dist/learned/combat-training-054` добавлены только reviewed manifest `e638e226889830383f7332ba882ab78fbc52861dfca582048be8a2686c016638` и индекс `3557b78217511c0f843984261d408bff825d8a1922b986d157c4b1ac329850ee`. В `dist/game/java.cfg` добавлены pin reviewed manifest и `sim053=ADVISE` с SHA индекса. В операторском `config-hashes.json` изменён один pin. Первый вызов замены остановился на пустом аргументе пути в .NET API. После подтверждения прежних трёх SHA замена завершилась атомарным перемещением в пределах одного каталога.

| Локальный файл | SHA-256 |
|---|---|
| `dist/BUILD_INFO.json` | `d0acab635d2e392de2b0891b46f91e6add652df03ea55a0861f8efc229723039` |
| `dist/game/java.cfg` | `0d2db3ccb63ea1bc42b1bfbcadc965b9e465a7c6e1fe45a713a982a4d360dd00` |
| `.phantom-local/owner-play-002/operator/config-hashes.json` | `fe96d1a59af0b0d82886276d677fb2d932921886c2e5f7c4ad5e94148e133fa6` |

`START.cmd` вернул 0 и подтвердил владельцев портов. LS 34224 слушает 2106/9014, GS 31000 слушает 7777. GS зарегистрировался как Bartz в 01:06:55 EET и загрузил 203 Geo-региона. MariaDB сохранила PID и время старта. Census `BartzNightCensus.java safety049` вернул 0 с classpath из кандидатного GameServer.jar и штатного JDBC. Первый вызов без GameServer.jar завершился на компиляции до подключения к БД. Read-only snapshot подтвердил 5 000 READY, 24 INCONSISTENT и 200 durable shop owners. Профиль 7 сохранил revision 9441, online 0, level 13, EXP 141343, SP 6875, HP 272, MP 280, lastAccess 1795560939093 и прежний SHA фонового компонента. Из 17 защищённых SHA 15 совпали с контрольным списком 052, ещё два совпали с новыми разрешёнными pins.

`STATUS.cmd` вернул 0 и подтвердил тот же GS, LS и PLAY. Снимок в конце наблюдения показал 128 ordinary и 32 из 32 dedicated scouts, всего 160 при cap 160, режим DEDICATED/ALWAYS, heap 12 GiB и пустую очередь pathfinding.

Естественное наблюдение длилось 356,3 секунды с 01:07:35 до 01:13:32 EET. Оба SIM-потребителя обработали по 99 ordinary открытий.

| Путь | Состояние и наблюдавшиеся изменения |
|---|---|
| NATIVE | V2 `ACTIVE`, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, режим `NATIVE`, `shotAware=true`. Квитанции 493→501, V1 rev2934→2938. В этом окне `requested=0`, `qualified=0`, `applied=0` у советника. Рост нативных квитанций подтверждает приём данных. |
| SIM049 | `VERIFIED` в ADVISE и FOLLOW, 423 строки, одно открытие export, прежнее поколение `c22fe167d789d3487327562f6fc7d0886aa5a22c670e8a8becb6260c984b1676`. 91 отказ предварительного фильтра, 8 неподходящих открытий, `EXACT_QUERY=0`, `EXACT_APPLIED=0`, `COMPATIBLE_APPLIED=0`. |
| SIM053 | `VERIFIED` в ADVISE, 1 520 строк, исходный terminal proof `b5870f9f9970bd231b56937554ad86025c11d43ce481d0b728709622a2c9185b`. Из 9 совпадений предварительного ключа все 9 отклонены по `SHOT_AUTO`. `EXACT_QUERY=0`, `QUALIFIED=0`, `SELECTED=0`, `PAID_APPLIED=0`. |

## K7. Итоговый scope, уборка и публикация

В scratch `D:/Temp/Codex/PhantomWorld/PHANTOM-SHOT-AWARE-SIM-RUNTIME-HANDOFF-054` после проверки владельца, reparse point, открытых файлов и процессов удалены `handoff-evidence`, `handoff-policy-evidence` и временный дубликат JAR отката 052. Удалено 42 516 746 байт. Перед удалением перенесено 41 622 байта текстовых доказательств и SHA-инвентарей. В `policy-evidence` осталось 14 043 778 байт, включая проверенный кандидат 054, его reviewed manifest, подтверждения K3/K5 и компактные прежние доказательства. Новый инвентарь сверён. Один комплект восстановления хранится в папке инцидента, где добавлено 20 887 343 байта checkpoint и отката. У дампа проверены SHA, заголовок и признак завершения. Рабочие данные и исторические backups сохранены. В работе оставлены только штатные LS 34224, GS 31000 и PLAY MariaDB 19068. Cleanup-блокеров нет.

Итоговый Git allowlist содержит один путь этого отчёта. `git symbolic-ref --short HEAD`, `git rev-parse HEAD`, `git rev-parse refs/remotes/origin/feature/phantom-world`, `git status --short --untracked-files=no`, адресные `git status --short -- <отчёт>` и `git ls-tree HEAD -- <отчёт и локальные пути метаданных>` использованы для проверки области. Удалённый baseline `e562aa094a5742a3ef5de2d0bac4e29921f6af8d` подтверждён через `git ls-remote --exit-code origin refs/heads/feature/phantom-world` и `git fetch origin refs/heads/feature/phantom-world:refs/remotes/origin/feature/phantom-world` с `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`. Проверки `git merge-base --is-ancestor <baseline или commit кандидата> HEAD` вернули 0. Публикация отчёта ограничена `git -c core.whitespace=cr-at-eol diff [--cached] --check -- <отчёт>`, адресным diff, `git add -- <отчёт>`, `git commit --only -m "docs(phantom054): record Bartz recovery and deployment" -- <отчёт>`, проверкой `git diff-tree --no-commit-id --name-only -r HEAD`, обычным `git push origin HEAD:refs/heads/feature/phantom-world` и независимой сверкой через `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Локальные конфиги, JAR и знания остаются за границей публикации.

Mojibake-маркеры в изменённых файлах проверены, совпадений 0.

Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены, совпадений 0.

Возобновлённое восстановление заняло около 14 минут до публикации, учёт Goal к завершению наблюдения показал 166 143 токена. Операции ограничились Bartz PLAY и задачей 054, без доступа к MAIN3308 и работ по 055.
