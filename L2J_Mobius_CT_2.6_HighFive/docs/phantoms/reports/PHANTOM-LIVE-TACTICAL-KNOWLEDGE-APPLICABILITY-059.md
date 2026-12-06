# PHANTOM-LIVE-TACTICAL-KNOWLEDGE-APPLICABILITY-059

Baseline `3db619b314b7ca8f1cb19b5e5f7ec25daa53f05d`, ветка `feature/phantom-world`. Все восемь файлов пакета совпали с манифестом. Пользователь подтвердил порядок работ после начального аудита.

Итог `FULL_IMPLEMENTED_TERMINAL` для разрешённой конечной кампании. Фактическое наблюдение на Bartz обосновало пустой новый план. Контролируемый перенос подтверждён нативной квитанцией, новые живые learned применения в этом окне не наблюдались.

## D1 / K0. Как терялись решения

Срез 6 декабря 2026 года в 17:16:54 EET, Bartz GS 7968, boot `001dab47-4d96-421e-adc8-71979029c8f8`. Одинаковый знаменатель 953 относится к обычным решениям, которые достигли соответствующего советника.

| Источник | Verified rows | Допуск на срезе | Exact query / submit / apply |
|---|---:|---|---|
| 049 с совместимостью 052 | 423 | 16 неподходящих открытий, 937 промахов по префиксу. Из них 222 class, 452 level, 263 gear | 0 / 0 / 0 |
| 054 из 053 | 1 520 | 16 открытий, 2 budget, 882 band, 50 prefix miss. Все 3 prefix match завершились `RISK` | 0 / 0 / 0 |
| 055 | 14 | 16 открытий, 2 budget, 882 band, 53 prefix miss | 0 / 0 / 0 |
| 056 | 855 | 16 открытий, 2 budget, 882 band, 48 prefix miss. Все 5 prefix match завершились `RISK` | 0 / 0 / 0 |
| 057 | 1 073 | 16 открытий, 2 budget, 882 band, 53 prefix miss | 0 / 0 / 0 |
| 058 | 157 | Старый наблюдатель не различал отказ в `mayConsiderSoloUtility`, пропуск в `utilityChoice` и отсутствие точной строки | 0 попаданий / 0 отправок / неизвестно |

Код полос 054–057 отказывает, среди прочего, при полном HP или MP и при ресурсах вне исходной области sampler. Счётчик `BAND_MISS` общий. Для 882 случаев неизвестно, какое конкретное условие сработало. `RISK` также агрегирует несколько причин, конкретный подтип для восьми решений отсутствует. До projection, policy, state key, generation и dispatch эти попытки не дошли. Гипотеза о промахе из-за дистанции для этого среза не подтверждена.

Сверка в 17:22:54 EET дала 122 выборочных записи 049, 22 агрегата и 18 уникальных четвёрок класс, уровень, оружие, NPC. `AUTO_SHOTS` 94, `NO_SUPPORTED_PROJECTION` 16, `TARGET_KIND` 8, `OTHER_ATTACKER` 3, `BUDGET` 1, busy/overflow 0. В планах 056, 057 и 058 было соответственно 12, 0 и 16 из 122 с учётом частот. Все 122 наблюдения находились вне квалифицированных префиксов 058. Чаще всего наблюдались рецепты 18/7/2369/20534 ×19, 18/8/2369/18342 ×19, 18/6/2369/20534 ×13 и 49/5/7/18342 ×11. Снимок не содержит точных MP, флагов заряда, геометрии и навыков этих боёв. Его нельзя воспроизвести в механическом replay.

4 271 допустимая пара в 103 профессиях служит знаменателем прежнего покрытия. 4 064 пары запланированы через 058, 207 остались без плана. 4 042 строки относятся к квалифицированным публикациям шести источников и могут перекрываться. Они не измеряют live applicability.

Штатные Status и последовательный Verify 056–058 подтвердили завершение и отсутствие прежних workers. У 056/057/058 подтверждены 855/1 073/157 строк. Статусы 049 и 053 соответственно `COMPLETE` и `COURSE_COMPLETE`, прежние workers отсутствовали. Read-only `safety049` на 127.0.0.1:33331 в 17:18:27 EET подтвердил 5 000 READY, 24 INCONSISTENT, 200 durable stores, профиль 7 offline, rev9441, EXP 141 343, SP 6 875, HP 272, MP 280, hash фона `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. LS 34224 и SQL 19068 принадлежали прежним процессам. Исходный lineage V2 `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, V1 3164, V2 453, NATIVE receipts 697, очередь 0.

## D2 / K1–K2. Перенос и прежние публикации

058 сохраняет исходный ключ. При отсутствии exact предпочтения 059 может использовать только конкретную строку 058 из загруженной verified generation. Для контактного single-hit melee сверяется механическая идентичность дефицитов и предзарядов, набора навыков и рангов, effective reach и LOS, направления, тайминга и входящего удара, распределения результатов, ресурсов и всех действий. Обе стороны должны оставаться в реальном контакте без движения или атаки в полёте. Нативный dispatch повторяет проверку и соблюдает прежние проверки получателя и владельца. В других геометриях 059 использует исходное точное сопоставление.

Прежние подписанные plan/terminal/index и pins читаются в прежнем формате. Изменённые семейства `UtilityProjection058` и `Creature` учтены в существующей проверке replay реестра. Новый режим использует явный pin одного 059 envelope.

## D3 / K3. Спрос и конечный курс

Обычный caller перед проверкой префикса отдаёт в память не более одной выборки на восемь решений. Учитываются отказ допуска, контекст и лимит, а координаты, имена и идентификаторы игровых объектов в файл не попадают. Срок наблюдения до 20 минут, 1 024 replayable ключа, 4 096 записей и 8 МиБ. Длительность курса до двух часов от исходного подписанного launch, 4–6 workers, до 2 048 новых ячеек и 131 072 paired blocks. Holdout закреплён по точному ключу контекста, поэтому повтор того же ключа не пересекает границу. Разные состояния одного боя могут попадать в разные части. Уже закрытые точные ячейки 058 исключаются независимо от победы, эквивалентности или неопределённого исхода.

## D4 / K4. Нативная проверка

DB-free перенос из подписанной строки 058 `dd6367d1d5254dac3caeec5d0beaf4a0357010d422fee90f955c72f4b4cbcda8`. Дистанция 8→9, взаимный reach 22, два exact ключа различались. Проверены границы 21/23, смена MP и направления, отзыв поколения. Штатный эффект 110:1 дал +1 800 PDef и −10 MP. Нативный счётчик зафиксировал 1 effect из 1 submission. Атрибуция фактического `NATIVE_EFFECT` в 059 реализована для scoped DEFENSE с подтверждённым MP debit и новым активным stock effect. Другие виды применения отражаются на доступных стадиях воронки.

Пересъём той же строки на DB-free stock подтвердил исходный exact key и mechanical key. Первый вариант пересъёма отказал, потому что `Player.setTarget` снимает выделение неопубликованного NPC в изолированном stock capture. Проверку выбранной цели оставили в живом допуске вместе с проверками spawn, LOS и aggro. Повторная проверка на release JAR прошла.

| Контроль | Фактический результат |
|---|---|
| 049 | 48 сравнений, digest `a3338c5b17ba53c8f3807ee8cf251f6cb03198bedf1e0bd4eb76a2ea7917f15f`. На исходном рецепте 4/22/2499/18320 OFF/SHADOW 3/3, ADVISE 0, нативная потеря цели 207 HP. Default-фикстура с классом 1 не входила в этот bootstrap и ответила `CLASS_MISS` |
| NATIVE051 и V1/V2 | 20 нативных receipts, 16 BSS, duplicate 1, hot reads 0, hot mean 1 695 нс. Ранее 051 сообщил 1 691 нс в том же классе проверки. Это два отдельных измерения lookup, без заявления о сопоставимой нагрузке всего GS |
| 055 | OFF/SHADOW 3/3, ADVISE 0, 29 HP урона, SS 2→1→0 |
| 056 | 128 сравнений, digest `7fa4c15e6b21c47ce13650bda035dd952270bf137d6f273f3f586c05bb96ca2d` |
| 057 | 6 исходных ячеек, digest `c7064304410e49a057f6e9a9fe2146111ec61d5891d8702db4227596a5981665`. Native bow/crossbow с расходом 3→0 боеприпасов, SPS/BSS с расходом 2→1→0 зарядов и 15 MP |
| 058 | 4 подписанные ячейки, digest `8b77bb89f5375218fe83752b329b2da7271d0f8f6da4777319629ebe740d09fa`. Старый и новый JAR воспроизвели один digest |
| 059 | DB-free observer roundtrip, подпись и отказ изменённому plan, неизменяемость accepted seal, исходный срок 7 200 секунд, пустой terminal и отказ изменённому индексу. Проверенный 059 перенос описан выше |

В `CombatTraining058InventoryChecks` 1 и 4 workers дали одинаковый paired proof для 110:1 с 16 блоками и 16 witness. В изоляции проверены 96 ячеек для проверки моделей и допуска. `PhantomDirectCombat057Checks` и `PhantomSoloUtility058Checks` подтвердили native rounding BOW, отдельный CROSSBOW и различие ROOT при контакте и на подходе.

## D5 / K5–K6. Сборка и Bartz

Один физический shadow из baseline в `D:/Temp/Codex/PhantomWorld/PHANTOM-LIVE-TACTICAL-KNOWLEDGE-APPLICABILITY-059/r059a`. Входы Ant guard указывали на живые зависимости только для чтения. WIP владельца в VillageMaster, ClanMember и сценариях 109 не входил в сборку. Один первый вызов Ant остановился до компиляции из-за отсутствия двух входов `OwnerProfileVerifier` в минимальном shadow. После добавления только `EnchantItemGroups.xml` и `EnchantItemData.xml` из baseline проверки 38 правил состоялись. Отрицательный guard с живым `-Dbuild` завершился ожидаемым exit 1.

`ant -f <shadow>/build.xml -Dlibs=<Bartz dist/libs> -Dbuild=<scratch>/build compile-tests combat-trainer jar` завершился exit 0 на JDK 25 и Ant 1.10.17. `jar --validate` для GS, LS и trainer дал exit 0. SHA исходных живых GS, LS и BUILD_INFO совпали до и после сборки. Кандидатный GS SHA `bdd2fdf154462a929e1a9d6d40f577bf8f68d62cbc4c2fbf897d25767ee17b3b`, game-code `d097ffd2c83da69e206ec9959ad4c5e6f96f7189dde4e06c4c8b84c8f0305a60`. Реестр `33e25969e59e67e4fb486c785e8abba873520290b5124924393429323851fa18` прошёл отдельную холодную проверку.

Штатные `STOPGS.cmd`, `STARTGS.cmd` и `STATUS.cmd` вернули exit 0. STOP подтвердил STORE и knowledge flush GS 7968. START зарегистрировал GS 33340, start ticks 639321693198141387, boot `f4156c62-f3e8-45a3-bc50-fe52f7aa80a1`. LS 34224, ticks 639321087506012215, и SQL 19068, ticks 639320775902546959, сохранились. Хеш LS остался `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501`, хеш нового java.cfg `050c327cb7bf807c8e23baaf1d95ac20f1b70a613dc853e3fdacb59e39e60324`, BUILD_INFO `3dbebd7ead9635e1e3f6a3181637e0719250a81743bc675e8c04c1f95a396af1`.

Postflight `safety049` в 17:56:46 EET вернул исходный профиль 7, 5 000 READY, 24 INCONSISTENT и 200 durable stores. Все 203 файла Geo совпали по имени, длине и SHA-256. Старые источники вернулись в VERIFIED в том же GS с 423/1 520/14/855/1 073/157 строками. На первом срезе новой JVM V1 3164, V2 459, NATIVE receipts 702 и очередь 0, lineage сохранился.

В 18:02:39 EET read-only progress census вернул 128 online обычных профилей, уровни 2–17. Среди 5 000 READY уровни 2 и 3 имели соответственно 1 568 и 1 015 профилей. В живой конфигурации ordinary target 128, 32 DEDICATED scouts и общий cap 160. Очередь V2 оставалась 0 на контрольных срезах. Очередь материализации учитывается отдельным механизмом и в этом числе не отражена.

Окно 059 началось в 17:56:58.627 EET на GS 33340 с envelope `8f0f7ee5e894d33b18b07e87da72e8f2137ae3cff5412c8d218da3e1437c8db9`. Операторский ключ копировался только между каталогами с ACL владельца и SYSTEM. Временная копия удалена после проверки live ACL.

Окно закрылось в 18:16:58.627 EET по исходному лимиту 20 минут. Первый durable checkpoint с `DEMAND_SEALED` появился в 18:17:50.170 EET. `demand.tsv` занял 14 853 байта, SHA `1ea9408fef245ac618a2a60a613a8b5ee28a1d1be413ca76687192ce275320bc`. В observer вошли 472 решения, сохранено 59 фактических контекстов. Dedup, busy, overflow и unavailable по 0. Сумма времени захвата 40,13 мс, среднее 0,68 мс на sample, максимальное 8,88 мс. Проверка дедлайна отсекает результат проекции, а отдельный нативный вызов может возвращаться уже после дедлайна. Очередь V2 на границах наблюдения оставалась 0.

| Результат перед prefix gate | Снимки |
|---|---:|
| `DEADLINE` | 22 |
| `NPC_ATTACK_IN_FLIGHT` | 18 |
| `OTHER_ATTACKER` | 7 |
| `SCENE` | 7 |
| `BASIC_OUTSIDE_RANGE` | 4 |
| `ACTOR_EFFECTS` | 1 |
| Replayable после полного допуска | 0 |

В новом спросе чаще встречались 31/5/2369/20532 ×16, 31/6/2369/20532 ×9, 18/9/2369/18342 ×8. Полные точные ранги, ресурсы и нативный набор кандидатов для replay этих отказавших состояний недоступны. `DEADLINE` означает недостающую проверку, поэтому 22 записи нельзя считать механически несовместимыми. Выборка наблюдателя относится к ordinary caller. Более широкий счётчик utility одновременно фиксировал 474 вызова, 474 prefix miss, 55 отказов scene в планировщике, 0 exact queries и 0 submissions. Эти этапы имеют разные знаменатели.

`BartzCombatTraining059.ps1 Seal` подписал план `861dd239cbd1648e63d309deef1f710ca1c1e1ada98012eeb6d3582e58fefb7f` из этого снимка. Seal SHA `490b695484eac13c7ec62f6a665263b6626343b8c0557c81167d28e4180edffb`. Отдельный `Verify` вернул exit 0 и подтвердил 0 новых ячеек, 0 reuse, 0 закрытых блоков. Train и holdout по 0. В сравнении baseline/candidate по held-out контекстам знаменатель 0, поэтому процент улучшения и реальная replay-польза в этом окне не оценены. Положительный нативный результат относится к изолированной проверке из K4.

В 18:18:50 EET GS 33340 принял точный seal. `Start -Workers 4 -MaximumWorkers 6` запустил единственный PID 21984 с прежним GS boot. Подписанный launch 18:19:29.941 EET задал deadline 20:19:29.941 EET. Статус `COURSE_NO_NEW_TRAIN_CELLS` зафиксирован в 18:19:29.981 EET. Рабочий процесс завершился. Запуск уже закрытого курса и живой Stop/Resume не выполнялись.

Отдельный холодный `Verify` вернул exit 0, terminal `935c54c58e3704f91a486810cda43f20fb1703ebb62e94be1980aa527a5746c4` и индекс `57dcede8faf92a72d391b135cc7c7786a43a9259be030a50970c42c9ae030af4`. Тёплый FOLLOW на GS 33340 в 18:19:50 EET показал `VERIFIED` и записал last-good `47d533e365f62e78319454ff4102216bcb042613a0b63bae5f5bdbebf16ba40d`. К 18:21:50 EET прошло ещё 78 вызовов utility-допуска. Все 78 остановились на префиксе, а число exact, compatible, proposed, submitted и native effect осталось 0. NATIVE V2 зафиксировал 706 обычных receipts, V1 3168, V2 462, очередь и pending 0. Все 4 042 старые строки остались VERIFIED. LS и SQL сохранили PID и время запуска. Дополнительного рестарта GS не было.

## D6 / K7. Доставка и уборка

Точный commit кода `b927e1bea6e6c159f4d67d60224a4ffe79fd93af`. Ниже пути этого коммита относительно High Five.

```text
java/org/l2jmobius/gameserver/model/actor/Creature.java
java/org/l2jmobius/gameserver/phantoms/background/PhantomVisibleAutoPlay.java
java/org/l2jmobius/gameserver/phantoms/combat/L2jCombatBackend.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomAreaControl131.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomNativeCombatAdvisor.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCompatibility057.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomTacticalDecision.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityAdvisor058.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityCourse058.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityProjection058.java
java/org/l2jmobius/gameserver/taskmanagers/AutoUseTaskManager.java
test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCompatibility057Checks.java
test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCompatibility057ReviewChecks.java
test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityNativeAdvice058Checks.java
test/java/org/l2jmobius/gameserver/phantoms/player/PhantomUtilityNative058Checks.java
tools/phantom-runtime/BartzCombatTraining056.ps1
tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/CombatTraining058Course.java
tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/CombatTraining058Plan.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatCampaign059.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatDemand059.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatFollow059.java
java/org/l2jmobius/gameserver/phantoms/combat/PhantomMechanicalContext059.java
test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatCampaign059Checks.java
test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatDemand059Checks.java
tools/phantom-runtime/BartzCombatTraining059.ps1
```

Git использован по `LIVE_AND_GIT.md`. Проверки ветки и scope включали `git rev-parse HEAD refs/remotes/origin/feature/phantom-world`, отдельные `git rev-parse HEAD` и `git rev-parse refs/remotes/origin/feature/phantom-world`, `git symbolic-ref --short HEAD`, `git status --short`, адресный `git status --short --untracked-files=all -- <java/test/tools или exact report>`, `git worktree list`, `git ls-files -- <java/test/tools>` и `git merge-base --is-ancestor 3db619b314b7ca8f1cb19b5e5f7ec25daa53f05d HEAD`. `git archive --format=tar <baseline> -- <build.xml, java, test, tools, dist/game/config, dist/game/data/xsd и два Enchant XML>` подавал только отслеживаемые входы в один физический shadow. Для доставки применены `git -c core.whitespace=cr-at-eol diff --check -- <пути>`, `git add -- <пути>`, `git -c core.whitespace=cr-at-eol diff --cached --check -- <пути>`, `git diff --cached --name-only -- <пути>`, `git commit --only -m <сообщение> -- <пути>` и `git diff-tree --no-commit-id --name-only -r HEAD`. Публикация идёт обычным `git push origin HEAD:refs/heads/feature/phantom-world` после `git fetch origin feature/phantom-world`. Команда независимой сверки `git ls-remote --exit-code origin refs/heads/feature/phantom-world`. SHA самого отчёта подтверждается в итоговом сообщении.

- Mojibake-маркеры в изменённых файлах проверены отдельным `rg`.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены отдельным `rg`.

Для live использованы `BartzCombatTraining.ps1 Status`, `BartzCombatTraining053.ps1 Status`, `BartzCombatTraining056/057/058.ps1 Status` и последовательный `Verify -ApprovedPlan <соответствующий старый SHA>`, `BartzNightCensus.java safety049` и `progress` через attested PLAY 33331. Оператор 059 использовал `Arm -RuntimeRoot <dist> -BuildRoot <scratch>/build -TestRoot <scratch> -SourceCommit <commit>`, `Seal`, `Verify`, `Start -Workers 4 -MaximumWorkers 6`, `Status` и итоговый `Verify` с `-ApprovedCampaign 8f0f7ee5e894d33b18b07e87da72e8f2137ae3cff5412c8d218da3e1437c8db9`.

Сохранены рабочий GS, прежние LS и SQL, исходные corpus и pins, новый реестр и один набор проверяемых файлов 059 в `dist/learned/combat-training-059`, `dist/learned/combat-training-059-follow` и `dist/tools/combat-training-059`. Они содержат обезличенный спрос, seal, launch, terminal, подпись, индекс, last-good, runner и минимальный журнал оператора. Данные и FOLLOW занимают около 18 КБ, runner и операторские файлы около 14,9 МБ.

После проверки владельца, канонического пути, reparse points, процессов и файловых locks удалены 14 438 файлов своего `r059a`, 286 724 612 байт. В объём входят сборки, изолированные fixtures и точечный rollback из GS JAR, java.cfg, BUILD_INFO и операторских хешей. Временный rollback и обе копии приватного signer удалены после использования, постоянный backup не создавался. Активных тестовых процессов и course writer нет, блокеров уборки нет. Продолжают работу GS 33340, LS 34224 и SQL 19068. 060 не начат.
