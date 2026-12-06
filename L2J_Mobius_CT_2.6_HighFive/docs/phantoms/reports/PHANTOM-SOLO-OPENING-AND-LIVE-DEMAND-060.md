# PHANTOM-SOLO-OPENING-AND-LIVE-DEMAND-060

Итог **PARTIAL**. Кандидат собран, проверен и установлен одним GS-only переходом. Живое окно зафиксировало 0 replayable контекстов. Условие K6 о положительном фактическом replay и адресном курсе осталось открытым.

Baseline `490b746f0e7234da5760e6d28e83a065828cc92e`, ветка `feature/phantom-world`. Все восемь файлов пакета в `L2J_Mobius_CT_2.6_HighFive/docs/phantoms/tasks/PHANTOM-SOLO-OPENING-AND-LIVE-DEMAND-060` совпали с длинами и SHA-256 в манифесте. В пакете есть `SOURCE_MAP.md` и `READ_SET.md`. Отдельных code-map и pattern-файлов рядом с задачей нет.

## D1 / K0. Причины отказов и baseline

В 059 из 953 обычных решений 049 отклонил 937 на префиксе, а 054–057 отнесли 882 к `BAND_MISS`. Проверка старых полос отклоняет полный HP, полный MP и состояния вне ресурсной области прежнего sampler. Точный подтип 882 отказов тогда не записывался. Эти отказы произошли до поиска точного ключа.

| Снимок | Решения | Выборка | Причины | Replayable |
|---|---:|---:|---|---:|
| Bartz 059, 20 минут | 472 | 59 | 22 `DEADLINE`, 18 `NPC_ATTACK_IN_FLIGHT`, 7 `OTHER_ATTACKER`, 7 `SCENE`, 4 `BASIC_OUTSIDE_RANGE`, 1 `ACTOR_EFFECTS` | 0 |

059 выполнял сбор фактов, проекцию, проверку caller policy и повторную сверку в одном вызове с бюджетом 600 мкс. Среднее время составило 0,68 мс, максимум 8,88 мс. Старый observer вызывался при расчёте тактики после захвата цели, а cache hit мог пропустить его вызов. У melee штатную команду инициирует `AutoPlayTaskManager`, у mage она проходит через `AutoUseTaskManager`. `Creature` вычисляет miss, crit, shield и damage до передачи в `HitTask`. `PlayerNativeWork` сохраняет исходный earned callback и проверяет lifetime получателя. `abortAttack()` может отправить `ActionFailed` без отмены callback.

До изменений `STATUS.cmd` подтвердил GS 33340 с ticks `639321693198141387`, LS 34224 с ticks `639321087506012215`, PLAY SQL 19068 на `127.0.0.1:33331` с ticks `639320775902546959`. Явная read-only транзакция `BartzNightCensus.java safety049` подтвердила 5 000 READY, 24 INCONSISTENT, 200 durable store owners. Профиль 7 сохранил revision 9441, offline, EXP 141 343, SP 6 875, HP 272, MP 280 и SHA фона `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. NATIVE V2 ACTIVE, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, rev471, 715 native receipts, очередь 0 на срезе 19:24:50 EET. Geo содержит 203 файла, 1 063 452 308 байт, SHA компактного списка путей, размеров и хешей `3a913eedd512f8b70eac88b6bf7ad558dc158065a4ee81cd1d30ada805309140`.

## D2 / K1–K2. Модель и совместимость

Owned-снимки 060 поступают при выборе цели, перед запуском melee/mage-команды и на следующей границе решения. В handoff переходят скаляры, перечисления и неизменяемые списки. Каталог, точный ключ, построение replay и вывод на диск обрабатываются вне тактического вызова. Очередь захвата ограничена и использует `tryLock`. Отказы оставляют штатной тактике управление. Состояния HP/MP и заряда точные, direct-only контекст допустим при двух законных действиях. Штатные native legality, reach, LOS, owner и spawn generation проверяются на текущем актёре.

Маркер pending хранит native identity, тайминг и распределение, вычисленное перед броском. Сэмпл результата из `HitTask` в модель не передаётся. В paired rollout уже назначенный удар обрабатывается до применения новых защитных коэффициентов к последующим ударам. Проверка dispatch допускает только актуальный exact-снимок. Если точное оставшееся время pending успело измениться, lookup возвращается к штатному выбору. В этой версии pending replay и native settlement проверены, а dispatch из физически изменившегося pending-снимка не засчитывается.

056/057/058/059 cold Verify на исходной поставке вернули exit 0. Суммарные 4 042 строки распределены по источникам 049/054/055/056/057/058 как 423/1 520/14/855/1 073/157. Сохранённый 059 terminal `935c54c58e3704f91a486810cda43f20fb1703ebb62e94be1980aa527a5746c4` имеет `COURSE_NO_NEW_TRAIN_CELLS`, 0 строк и индекс `57dcede8faf92a72d391b135cc7c7786a43a9259be030a50970c42c9ae030af4`.

Холодный `published-verify` на финальном JAR подтвердил прежние 054–059, включая 059 last-good `47d533e365f62e78319454ff4102216bcb042613a0b63bae5f5bdbebf16ba40d`. `published-legacy` подтвердил исходный 049 с 423 строками. В реестр `d3e0d451a0653c6a5c7f0160ff5ea415294b40ad054659a074e86a2dff029b76` добавлен исторический reader 059. Для общих семейств, затронутых 060, использовано парное воспроизведение c проверкой точного candidate JAR. Старый и новый JAR дали одинаковые байты контрольного снимка 059 и одинаковую нативную квитанцию на 8→9 при reach 22. Зафиксированы −10 MP, +1 800 PDef и отзыв поколения. Подмены файла, proof, stock, JAR и поколения отвергнуты.

## D3 / K3. Реконструкция спроса и контроль курса

Подпись и SHA-256 запечатанного `demand.tsv` 059 `1ea9408fef245ac618a2a60a613a8b5ee28a1d1be413ca76687192ce275320bc` подтверждены. 59 наблюдений дают 15 сочетаний класс/уровень/оружие/NPC. Полные gear и skill ranks отсутствуют во всех 59 записях. DB-free preflight прошёл 10 `DEMAND_STOCK_RECONSTRUCTED` вариантов с полными HP/MP, 7 fighter и 3 mage. Наиболее частые исходные рецепты 31/5/2369/20532 ×16, 31/6/2369/20532 ×9 и 18/9/2369/18342 ×8. Во всех трёх stock-рецептах проверены basic `0/0` и `3/3`. Два `DUALFIST` сочетания и три сочетания с одним действием получили отдельный отказ.

Отдельный изолированный stock-вариант 10/4/6/20481 с 30% HP и полными 91 MP квалифицировал `1177:1`. 16 paired blocks дали одинаковый proof при одном и четырёх workers. Подписанный plan `48ed545adbf39047c95d6e1847f8b6d520b74b1d01c9c4c73d68cfcaea529cee`, terminal `a8550b95d65c733d724e17c26e2be0e055aa0c7e4db6fc5379734ab090b2dc30`, index `153d6747c79d439738f43f97473bded0f45eca8ff1c619c187b6a9be459e7682`. Этот control terminal принадлежит DB-free fixture. Реальный 060 план допускает `OBSERVED_REPLAY`, splits привязаны к связанным рецептам, launch привязан к одному GS и одному seal. Лимиты составляют 2 048 ячеек, 131 072 blocks, 4–6 workers и два часа от первого launch.

## D4 / K4. Нативный исход

`native060-pending` на штатном `doAttack` подтвердил видимый single-hit windup и снятие маркера после settlement. На первом успешном контроле время до hit было 897 034 500 нс, HP 170→161. Повтор показал штатный miss с 170→170. Оба исхода исполнились с прежней нативной задачей.

`native060-terminal` проверил подписанный terminal и recapture, отклонил подстановку через изменение MP и выполнил проверенный `1177:1` по точному получателю. Цель потеряла 62 HP, нативный writer списал 9 MP. Измерение MP по разности поздних кадров первоначально смешало цену навыка с побочным изменением MP при level-up. Повтор использовал точную квитанцию MP writer фазы hit с одноразовым TEST nonce. JDBC pool в изолированных Java-проверках оставался неинициализированным.

| Регрессия | Итог на финальном JAR |
|---|---|
| 049 | `OFF/SHADOW` выбрали действие 3, `ADVISE` выбрал 0, нативная потеря цели 201 HP |
| 051 | Повтор `native051` exit 0, 20 native receipts, 16 нормализованных BSS, один дубль, 0 чтений с диска при hot lookup, среднее 1 170 нс. Первый прогон пропустил начальный refresh из-за дедлайна холодного запроса |
| 055 | Native stock parity прошёл для SS, SPS и BSS. Прошлый learned A/B отдельно не запускался, для него требуются источники аттестации 053 в изолированном runtime |
| 057 | `native057` exit 0, боеприпасы BOW/CROSSBOW 3→0, SPS/BSS 2→1→0, расход 15 MP |
| 058/059 | Нативный перенос `110:1` 8→9 и одинаковые байты записи механики, см. K2 |

## D5 / K5–K6. Сборка и Bartz

JDK 25 и Ant 1.10.17. Физический shadow `D:/Temp/Codex/PhantomWorld/PHANTOM-SOLO-OPENING-AND-LIVE-DEMAND-060/r060a` создан из отслеживаемых источников baseline. Из локального checkout перенесены адресно только исходники 060. WIP VillageMaster, ClanMember и сценарии 109 исключены. `ant compile-tests combat-trainer jar` exit 0. `jar --validate` для GS, LS и trainer exit 0. Отрицательный Ant055 guard на наложении build на datapack в shadow вернул ожидаемый exit 1 до сборки. Bartz `-Dlibs` служил только входом.

Commit кода `3788c989b11677f5dcd27e3c5a4ee5888576d79f`, 34 адресных файла. Кандидат GS `b21a7138dce4a53f66089da7e87ef2f885164385eb3225a2de3b10f43db46dad`, game-code `48691258f894bf6f0c41e185a6f16b405222e9e9307ad7971f6189147cbd4877`, trainer `581cf87d45f4ee374d6f395635ac4483ddf09b27d808332023742f62a63a7605`. Единственный envelope `908f5cd79048fe30e93cb19aea5df13e22fa621368222e6fb453e93e779d273c` подготовлен `BartzCombatTraining060.ps1 Arm ... -TestRoot <r060a>` с exit 0 и закрытым ACL signer. До STOP SHA живых JAR обоих серверов, `java.cfg` и `BUILD_INFO` совпали с baseline. Адресный rollback содержит три файла GS, каждый совпал с исходным SHA.

Штатный `STOPGS.cmd` вернул exit 0 и подтвердил `STORE and knowledge flush confirmed` для PID 33340. После его выхода установлены проверенные JAR GS, конфиг SHA `e30290602fcdd6611c766ce837b11c83bc60fae236eb10538ffc37ca67441ebb`, `BUILD_INFO` SHA `39394cbec142ad0b9f4891efefae611c467f0ed4042c55d082c3d57610ab4738`, один reviewed TSV и три каталога 060. SHA работающего LS остался `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501`.

Единственный `STARTGS.cmd` вернул exit 0 и открыл 7777 у GS 24620, ticks `639321758485718704`. Скомбинированная команда вернула exit 1 на последующем `STATUS` из-за прежнего операторского пина `game/java.cfg`. Адресно обновлён только этот пин `config-hashes.json` после сверки всех прочих записей и сохранения прежнего файла в rollback. Повторный `STATUS` вернул exit 0 на том же 24620. LS 34224 и PLAY SQL 19068 сохранили PID и ticks. Повторного запуска GS не было.

После запуска совпали имя, размер и SHA всех 203 Geo. На срезе 19:46:56 EET `safety049` подтвердил исходный профиль 7, 5 000 READY, 24 INCONSISTENT, 200 durable shop owners. Первый progress-срез через две секунды зафиксировал 126 online, уровни 2–17, 1 566 READY уровня 2 и 1 013 уровня 3. Target остаётся 128 ordinary плюс 32 DEDICATED scouts, cap 160. В первой записи ACTIVE на GS 24620 вернулись 4 042 строки и исходный терминал 059. V2 rev474, 718 native receipts, очередь и pending 0, исходный lineage сохранён.

Приём живого спроса начался в 19:45:56.089 EET на GS 24620 с boot instant `2026-12-06T17:44:08.571Z`. Предельное время захвата 20:05:56.089 EET. Status `OBSERVING` подтверждён в том же процессе и с точным envelope.

Запечатанный `demand.tsv` подтверждён checkpoint в 20:06:46.605 EET. Заголовок фиксирует ровно 1 200 000 000 000 нс захвата. Длина файла 3 356 байт, SHA-256 `26ec4a0fc6193d808517f24b9e0fe52c352217f9c6b129f8b0ff97928fdec2cf`.

| Этап 060 | Фактический счётчик |
|---|---:|
| Вызовы с owned boundaries | 2 244 |
| Попытки захвата | 2 140 |
| Записанные наблюдения | 2 135, 37 агрегатов |
| Полный HP / полный MP среди попыток | 1 304 / 2 128 |
| Дубли / drops | 6 / 103 |
| `SCENE` | 1 245 |
| `ONLY_ONE_LEGAL_ACTION` | 521 |
| `ACTOR_EFFECTS` | 225 |
| `UNKNOWN_PENDING_NPC_HIT` | 114 |
| `UNSUPPORTED_MULTI_HIT_WEAPON` | 22 |
| `DEADLINE` | 8 |
| Переданы проектору / полностью replayable | 0 / 0 |

Верхние оценки p50 и p95 захвата по гистограмме составили 65 535 и 524 287 нс, максимум 2 876 100 нс. Для проектора время не измерялось, поскольку он не получил ни одного снимка. В 059 наблюдался 1 из 8 поздних вызовов, в 060 учитываются разные owned boundaries. Поэтому 22 и 8 `DEADLINE` приведены как абсолютные счётчики разных выборок.

Наибольший остаточный отказ `SCENE` агрегирует проверки актёра и NPC перед чтением действий. В этом файле отсутствует измерение того, какая проверка сработала у каждого отказа. `ONLY_ONE_LEGAL_ACTION` означает, что в текущем наборе допущенных и готовых действий хватило только одного варианта. Эти записи не содержат полного snapshot с gear и ranks. Stock-реконструкции отдельно подтверждают модель в изоляции и не восстанавливают недостающие факты фактического окна.

На GS 24620 состояние осталось `DEMAND_SEALED`, план, seal, launch, terminal и worker отсутствуют. Train, holdout, verified advice и native receipts 060 имеют нулевой знаменатель применимости. Для окна не найдено проверяемого reuse. Pulse в 20:07:46 EET подтвердил старые 4 042 строки, прежний terminal 059, rev481, 726 native receipts, queue/pending 0 и исходный lineage. Последний `progress` показал 128 online, уровни 2–17, 1 565 READY уровня 2 и 1 011 уровня 3. `safety049` подтвердил исходный профиль 7, 5 000 READY, 24 INCONSISTENT и 200 durable stores. GS 24620, LS 34224 и PLAY SQL 19068 работают с проверенными стартовыми ticks.

## D6 / K7. Публикация и уборка

Команды первичной проверки Git включали `git rev-parse --show-toplevel HEAD`, `git symbolic-ref --short HEAD`, `git status --short --branch --untracked-files=normal`, адресный `git status --short -- <пути 060>`, `git worktree list --porcelain`, `git merge-base --is-ancestor 490b746f0e7234da5760e6d28e83a065828cc92e HEAD`, `git fetch origin` и `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. Разрешение на эти проверки задано AGENTS и `LIVE_AND_GIT.md`. Модельные семейства сверены через адресный `git diff -- <PhantomPaidCombatProjection.java> <PhantomReserveShots055.java> <PhantomCombatDemand059.java>`. Источники для shadow прочитаны `git archive --format=tar --output=<r060a>/baseline.tar HEAD -- <build.xml java test tools config xsd EnchantItemGroups.xml EnchantItemData.xml>`, после распаковки архив удалён.

Для адресного commit использованы `git add -- <allowlist>`, `git -c core.whitespace=cr-at-eol diff --check -- <allowlist>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <allowlist>`, `git diff --cached --name-only -- <allowlist>`, `git -c core.whitespace=cr-at-eol commit --only -m <subject> -- <allowlist>` и `git diff --name-only HEAD^ HEAD`. Точный source allowlist из 34 файлов проверен сравнением ожидаемых и опубликованных путей commit `3788c989b11677f5dcd27e3c5a4ee5888576d79f`. Репозиторные live JAR, INI, learned, operator pins и секретный ключ в commit не входят. Обычная публикация выполняется `git push origin HEAD:refs/heads/feature/phantom-world`. Независимый `git ls-remote --exit-code origin refs/heads/feature/phantom-world` сверяется с `git rev-parse HEAD`, SHA отчёта и результат приводятся в итоговом сообщении.

- Mojibake-маркеры в изменённых файлах проверены, совпадений нет.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены отдельно, совпадений нет.

В каноническом `dist/learned/combat-training-060` оставлены 4 167 байт с envelope и запечатанным спросом. `dist/tools/combat-training-060` занимает 14 977 857 байт и содержит runner и ограниченный ACL signer незапущенного курса. `dist/learned/combat-training-060-follow` подготовлен под тот же envelope. Долгосрочный backup отсутствует. Сохранены исторические публикации 049–059 и прежние pins.

Объём собственного `r060a` перед удалением составил 264 872 769 байт в 31 987 файлах, около 253 МиБ. В него входили shadow, DB-free прогоны, промежуточные evidence и временный rollback из четырёх проверенных файлов GS и операторского пина. Перед `Remove-Item -LiteralPath <exact r060a> -Recurse -Force` сверены канонический путь, `.codex-owned.json`, отсутствие reparse points и живых writers. Для всех файлов прошла проверка на эксклюзивное открытие. Команда вернула exit 0, `r060a` отсутствует. Блокеров уборки нет. Активны только относящиеся к наблюдению штатные процессы GS 24620, LS 34224 и PLAY SQL 19068. 060 worker отсутствует. MAIN3308, Computer Use, Attach, HotSwap, force и SQL writes не использовались. 061 не начат.
