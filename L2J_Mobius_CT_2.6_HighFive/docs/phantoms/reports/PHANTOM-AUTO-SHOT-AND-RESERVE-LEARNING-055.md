# PHANTOM-AUTO-SHOT-AND-RESERVE-LEARNING-055

**SUCCESS.** Bartz работает на 055 с 14 проверенными строками. Функциональный нативный apply подтверждён в изолированной сцене. Естественное применение в коротком окне имеет статус `LIVE_NOT_OBSERVED`.

## D1 / K0. Исходное состояние и защита Ant

Ветка `feature/phantom-world`, `HEAD` и независимый ответ GitHub `f5dacecf9247167b99b65a1b1aacb09a0dda54a6`. `git fetch origin` и проверка ancestry прошли. Восемь файлов из `MANIFEST.json` пакета внутри High Five совпали по длине и SHA-256. Перечитаны корневые и модульные правила, README, применимые разделы master plan, workflow, task package, efficiency и release, отчёты 053/054. Для реализации использованы `READ_SET.md` и `SOURCE_MAP.md`, штатные ветки Creature/Skill/Player, границы PlayerNativeEvidence, тесты 049/051/053/054 и GS-only оператор Bartz.

До правок `STATUS.cmd` подтвердил GS 31000, LS 34224 и MariaDB PLAY 19068 на 127.0.0.1:33331. `safety049` через `WITH CONSISTENT SNAPSHOT, READ ONLY` подтвердил 200 durable shop owners и профиль 7. Для профиля совпали `INCONSISTENT`, revision 9441, online 0, lastAccess 1795560939093, level 13, EXP 141343, SP 6875, HP 272, MP 280 и SHA фона `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. В первом свежем снимке 054 из 1 091 обычного открытия 30 совпали по префиксу, а 26 отказов пришлись на `SHOT_AUTO`. Точных запросов не было. 053 сохранял `COURSE_COMPLETE` с 7 769 закрытыми слотами и 1 071 253 charged blocks.

Красный контроль заменил обе одноразовые заглушки, переданные старому `jar` как `-Dlibs`, и вернул 41 по контрольной проверке SHA. Новый `jar` пишет в `build.dist.libs`. Результаты `compile-tests` и `combat-trainer` также находятся внутри build. Java-проверка канонических путей отклоняет пересечение с datapack и dependency inputs, выход из build, алиасы выходных файлов и hardlink к защищённому серверному JAR. Прямое перенаправление `build.dist.libs` и обход через junction получили exit 1 до компиляции. Оба защищённых sentinel SHA сохранились. ZIP-проверка подтвердила ровно по одному JAR GS, LS и dependency с ожидаемыми байтами. Goal034 использует отдельные кандидатные JAR и classpath библиотек. DB-backed запуск Goal034 не выполнялся.

Рабочие GS `3eb573e9f067b5b559b59afe12b73200b604fbd3932827943e03c7182e25b22e`, LS `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501` и BUILD_INFO `d0acab635d2e392de2b0891b46f91e6add652df03ea55a0861f8efc229723039` совпали до и после сборки. Сборка JDK 25 и Ant 1.10.17 выполнялась в одном физическом shadow. Live `libs` использован только как вход. Связанные локальные изменения VillageMaster и ClanMember заменены baseline-вариантами в shadow по двум точным обратным diff. Подмена цели `owner-profile-validate` использована только в изолированной source-only обёртке, чтобы её штатный `OwnerConfig Apply` не трогал рабочие конфиги. Цель `ant verify` с SQL-маршрутами не запускалась.

## D2 / K1. Фазы заряда и допуск

055 использует отдельные `solo-scalar-shot-reserve/055/1` и `stock-auto-reserve/055/1`. Обычная атака с auto и без предзаряда может впервые оплатить заряд после удара. Штатная подготовка при наличии запаса может оплатить первый удар. Промах сохраняет готовый SS. Для прямого навыка заряд влияет на время каста, если присутствует на старте, и на эффект, если присутствует к моменту попадания. Финализатор timed-каста пополняет заряд при активном auto. Храним отдельно начальный запас, оплату текущего действия, следующий предоплаченный заряд, остаток и auto-флаг. Потенциальный предзаряд на выходе добавляет одну оплату к пределу 32 действий, поэтому достаточно 33 доступных оплат. Конечный остаток сравнивается в штуках, а при dispatch повторно сверяется фактический остаток даже у обильного запаса.

Сохранены нативные предметы, обработчики, расчёт грейда и цена оружия. В непрерывном смешанном бою попытка recharge может снять auto у исчезнувшего стека другого канала. Пара конкурирующих стаков одного канала, неподтверждённое оружие или обработчик, дальние и многократные атаки отклоняются. В зоне melee с одинаковыми механическими фактами дистанция отдельного шага не меняет ключ. Дальность, видимость и законность каждого действия сверяются при захвате и перед dispatch. В обычном solo PvE кандидат недоступного по штатному оружейному ограничению навыка исключается из базового выбора. Красный контроль воспроизвёл Power Shot 56 с мечом как причину `STOCK_CHOICE_ABSENT`.

## D3 / K2. Дополнительное обучение и публикация

Точное чтение sealed 053 и адресный пересъём выбрали четыре сцены из свежей выборки auto 049. Это class/level/weapon/NPC `31/7/2369/20532`, `31/6/2369/20532`, `18/6/2369/20468` и `10/9/7/18342`. Каждая имеет допустимые альтернативы в полосах HP/MP 1/1. Выбор включал оплаченные stock precharge, auto без стартовой подготовки, обильный и конечный запас, SPS/BSS и смешанный канал. Закрытый курс 053 использовался для проверки происхождения и точного пересъёма четырёх сцен. Полной тренировки 053 или 049 не было.

Четыре DB-free lanes закрыли 20 из 20 клеток за 18,7 с. Выполнены 1 280 matched blocks, 1 212 содержали заряженное попадание. Итог 18 `PREFERRED` и два `BUDGET_INCONCLUSIVE`. У четырёх победивших вариантов не было собственного заряженного попадания, поэтому доступны 14 qualified rows. В 11 строках есть SS, в двух SPS, в двух BSS. Смешанная строка учтена по обоим каналам. Источник `52fd3f71a6a1b1eb57e3b7655801d49b35f71faea4a57e4f24b14bf6bf7c47df`, terminal proof `127e0dd59bafc8aad0aeadc9c07f6d858bbd2f7015f3666e5cd05615e86620dc`, индекс `3d58e1cc3e7fe50dec0eac4e2679a6923be31c01c44dfd8ffe084868a085d967`. Размеры 1 547, 15 913 и 2 964 байта. Холодная проверка связала все 14 строк со сценой, режимом, выбранным действием и хешем свидетельства. Подмена действия или количества при прежнем доказательстве отклонена.

## D4 / K3. Нативное применение

Открытие 055 разрешено только для обычного материализованного solo PvE и отдельного закреплённого поколения. Используется допуск 054 с запасом выживания 18% HP, проверкой угрозы, полной цели и текущих действий. Проверки между выбором и dispatch сохранили lease, оружие, предмет, точный остаток и auto-флаги. `SAME_CHOICE` не считается применением. Конфликт прошедших квалификацию источников возвращает штатный выбор.

Контролируемый DB-free A/B использовал настоящую строку 055, ordinal 10, class 18 / level 6 / weapon 2369 / NPC 20468 / SS 1835. OFF и SHADOW выбрали Power Strike 3, ADVISE выбрал обычный удар 0. Нативный удар снял 31 HP. Один receipt зафиксировал `2 → 1 → 0` и раздельно учёл первую оплату и recharge. Изменения количества, auto-флага и HP цели остановили dispatch. Отзыв поколения остановил повторный dispatch. Первоначальная проверка нативного урона и расхода прошла, но квитанция оставалась нулевой, поскольку привязка читала маркер после его потребления `takeBasicAttack`. Подтверждение перенесено после recharge того же нативного callback. Для навыка подтверждается `CastIdentity` и тот же нативный положительный HP receipt в финализаторе. Условия NATIVE051 и поток V1/V2 остаются собственными.

В финальной DB-free проверке stock SS снял 84 HP первым ударом без заряда и 166 HP следующим предзаряженным ударом. Остаток `4 → 1 → 1`, auto выключился при нехватке. SPS и BSS для Wind Strike 1177:5 дали 251 и 1 045 HP, оба с `7 → 4 → 1` и готовым следующим зарядом. HP Stone Golem в двух магических контролях умножен на восемь только в фикстуре, чтобы исключить выдачу награды. Фикстура также проверила отказ неподходящего грейда и сохранность независимого физического стека в смешанном режиме.

## D5 / K4–K5. Совместимость и сборка

`ant verify055` в source-only shadow выполнил `jar`, `compile-tests` и `combat-trainer`, exit 0. `jar --validate` прошёл для GS, LS и trainer. Кандидат GS `14886f88e31f9d95bbe858f2e30d5cbe4e5f45ced3a070e2edf6e020ff533a82`, game-code `00b859a202205c73bfabb67398415701971383aaf613d03819de572ef9313f7f`, reviewed pin `582bd17ba1eb65edef6798f5de257143a62968e29e63eb37eb5f063d458636c7`. Сверены 20 точных исходных и тестовых файлов между checkout и shadow. JDK выдал предупреждения существующих тестов об internal/deprecated API. Нативные фикстуры загрузили некоторые службы, которые сообщили об отсутствующем JDBC pool. SQL в фикстурах не открывался.

Все девять focused маршрутов итогового JAR вернули exit 0. Прошли `PhantomReserveShots055Checks`, `PhantomShotSimIndex054Checks`, `PhantomShotSimIndex055Checks`, `PhantomPaidSimAdvisor054Checks`, stock 055, native 055, native 054, parity 049 и native 051. Беззарядный replay 049 сохранил SHA `a3338c5b17ba53c8f3807ee8cf251f6cb03198bedf1e0bd4eb76a2ea7917f15f` на 48 сравнениях. Холодная загрузка 054 подтвердила совместимость с 049 FOLLOW. Старый контролируемый 054 на NPC 20121 сохранил OFF/SHADOW 3 и ADVISE 0 при четырёх SS. NATIVE051 для 1177:5 применил прогноз 112,404 при 113,659 в OFF и SHADOW.

## D5 / K6. Один GS-only переход Bartz

`STOPGS.cmd` завершился с exit 0 и вернул `STORE and knowledge flush confirmed` для 31000. Совпали PID, время старта и nonce квитанции, `knowledgeSaved=true`. Подтверждение получено 6 декабря в 02:13:52 EET. Кандидат установлен после выхода старой JVM. `STARTGS.cmd` и `STATUS.cmd` вернули exit 0. GS 34804 с UTC ticks `639321128923136667` зарегистрировался как Bartz. LS 34224 с UTC ticks `639321087506012215` и PLAY MariaDB 19068 с UTC ticks `639320775902546959` сохранили PID и время старта.

Установлены GS, BUILD_INFO, два адресных pin-файла и четыре immutable артефакта. `BUILD_INFO.json` SHA `3456df1884d805740cb5e659a9567b38cb2ddda5c14637b8a1e7eedb08b86b25`, `game/java.cfg` SHA `04778ffd5abb2d8cea2338239216d2e8a90106159e866dbf2fe0c688a6586315`, операторский `config-hashes.json` SHA `76f4de1fe342ddafa9d5c0f34096d2195dd9dbb01710e2405a7b146786fb824c`. В `dist/learned/combat-training-055` лежат `.reserve-source`, `.reserve-proof` и `.shot-sim`. В `combat-training-054` добавлен новый reviewed manifest, старый проверен по прежнему SHA. `sim055=ADVISE` закреплён SHA нового индекса.

Postflight `safety049` подтвердил 5 000 READY, 24 INCONSISTENT, 200 durable shops и исходный профиль 7. Из 17 сверенных SHA шестнадцать прежние, один соответствует новому pin GS java.cfg. V2 ACTIVE сохранил lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`. В 02:16:31 EET были 524 NATIVE receipts и V1 revision 2977. 049 FOLLOW, 054 и 055 получили `VERIFIED`, загрузили соответственно 423, 1 520 и 14 строк. Геоданные 203 региона, DEDICATED/ALWAYS, ordinary target 128 и scouts requested 32, cap 160, heap 12 GiB.

Окно 02:16:31–02:21:27 EET длилось 295,7 с. Каждый SIM-путь обработал 55 обычных открытий. Совпадений префикса, точных запросов и применений не было. Для 055 итог естественного наблюдения `LIVE_NOT_OBSERVED`, функциональный K3 подтверждён отдельным контролем выше. NATIVE receipts `524 → 525`, V1 revision 2977. В выборках физического присутствия фиксировались 127 ordinary + 32 scouts и 128 ordinary + 31 scout, всего 159 при cap 160, очередь pathfinding 0. Финальный `STATUS` подтвердил те же три процесса.

## D6 / K7. Scope, публикация и уборка

Исходный коммит `ab0757e51be4ab71fad8599d64b87895f8af16d2`. Обычный `git push origin HEAD:refs/heads/feature/phantom-world` вернул exit 0. Независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world` вернул этот SHA. Отчёт публикуется отдельным коммитом, поскольку установленный BUILD_INFO уже привязан к исходному коммиту.

Точный исходный scope из 20 файлов:

- Ant и тестовый запуск Goal034: `build.xml`, `tools/AntBuildPaths.java`, `PhantomBlackBoxLocalStackGoal034.java`.
- Нативные точки подтверждения: `Creature.java`, `PlayerNativeEvidence.java`.
- Модель и потребитель: `PhantomCombatMatchedProjection.java`, `PhantomCombatScalarTraining.java`, `PhantomNativeCombatAdvisor.java`, `PhantomPaidCombatProjection.java`, `PhantomPaidSimAdvisor.java`, `PhantomReserveShots055.java`, `PhantomShotSimIndex.java`, `PhantomTacticalDecision.java`.
- Trainer: `PhantomShotAwareCombatTraining.java`, `CombatTraining055Supplement.java`.
- Focused tests: `PhantomReserveShots055Checks.java`, `PhantomReserveShotsNative055Checks.java`, `PhantomShotSimIndex055Checks.java`, `PhantomPaidSimNative054Checks.java`, `PhantomPickup109Checks.java`.

Для baseline и границ применены `git symbolic-ref --short HEAD`, `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, `git worktree list`, `git status --short --branch --untracked-files=normal` и адресные `git status --short -- <пути>`, `git ls-tree -r --name-only <baseline или HEAD> -- <точные пути>`, `git merge-base --is-ancestor f5dacecf9247167b99b65a1b1aacb09a0dda54a6 HEAD`, `git fetch origin`, `git ls-remote --exit-code origin refs/heads/feature/phantom-world`, `git diff --name-only -- <исходные области>` и `git diff --numstat -- <два WIP-файла>`. `git diff --no-color -R -- <два WIP-файла>` применялся для сверки восстановления только в shadow. Публикация ограничена `git -c core.whitespace=cr-at-eol diff [--cached] --check -- <allowlist>`, `git diff --cached --name-only -- <allowlist>`, `git add -- <allowlist>`, `git commit --only -m <subject> -- <allowlist>`, `git diff-tree --no-commit-id --name-only -r HEAD`, обычным push и независимым readback. Чужой WIP, локальные данные и конфиги остались вне публикации.

Scratch `D:/Temp/Codex/PhantomWorld/PHANTOM-AUTO-SHOT-AND-RESERVE-LEARNING-055/r055` удалён, 17 914 файлов и 262 761 114 байт по логическому размеру. Три отдельные маркированные папки focused проверок освободили ещё 800 605 байт. Временная проверенная точка из четырёх файлов в `D:/Backups/PhantomWorld/PHANTOM-AUTO-SHOT-AND-RESERVE-LEARNING-055/r055` удалена после отдельного разрешения владельца, 14 034 493 байта с метаданными. Первоначальное совместное удаление было отклонено авто-проверкой из-за отдельного согласия на backup. Оба точных пути проверены по маркерам, reparse points, активным Java-процессам и открытым файлам. Исторические backups сохранены. Рабочие файлы доказательств остаются в dist для загрузки 055 и cold readback. Собственных тестовых процессов и cleanup-блокеров нет. Штатные GS, LS и PLAY продолжают работу.

Команда 053 полного курса, MAIN3308, Computer Use, Attach, HotSwap и force имеют статус `NOT_RUN`. Задача 056 не начата. По счётчику Goal к финальному оформлению прошло около 52 минут и около 1,0 млн токенов с учётом инструментального контекста. Объём выше ориентира пакета из-за проверки двух исторических форматов на том же JAR и отдельных контролей нативной привязки оплаты и STORE.

### Mojibake

Mojibake-маркеры в изменённых файлах проверены, совпадений нет.

### Escaped Cyrillic

Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены отдельно, совпадений нет.
