# PHANTOM-SOLO-CLASS-ABILITIES-AND-KNOWLEDGE-COMPATIBILITY-058

Bartz, 6 декабря 2026 года, Europe/Chisinau. Ветка `feature/phantom-world`, baseline `e4a0d29d1f66b91094dc55d7a72abe287cadd00f`, исходники поставки `8790540b80a165d7f97f3b32ba6767687a075bdc`.

## D1 / K0. Приобретённые ранги и прежнее покрытие

Инвентаризация охватила 103 профессии, 4 271 законную пару «профессия–уровень» в пределах 1–85, 43 749 записей канонического открытия рангов, 7 172 точных определений без пропусков и 160 749 наблюдений приобретённых рангов. Из них 58 649 пассивных наблюдений с нативной механикой. Строки `C/D/A/P/S` хранят открытие ранга, XML-определение и список обработчиков, фактически доступный ранг, исход пары и итоги. Указываются тип цели, область действия, условия, MP/HP, предметы, заряды, дальность, время и типизированная пригодность. Инвентарь помечает отличия экипировки и состояния сцены от дневного снимка без оружия.

Курсы 056 и 057 естественно завершились. Штатный `Status` подтвердил отсутствие писателей, последовательный холодный `Verify` завершился с кодом 0. Первая пара параллельных запусков `Verify` столкнулась с общим lock и была повторена последовательно. У 056 было 20 396 закрытых ячеек, у 057 было 7 080. Уникальные плановые и закрытые пары — 2 655 и 1 865 соответственно по курсам. 057 добавил 327 пар, объединение достигло 2 982 пар, осталось 1 289 пробелов. Объединение пар с квалифицированными строками составило 537. Геометрия навыка нашлась у 1 174 из 1 289 прежних пробелов. Нативное условие Recharge запрещает самолечение ресурсом в 224 наблюдениях ранга.

Полный gzip-инвентарь сохранён в `D:/Temp/Codex/PhantomWorld/PHANTOM-SOLO-CLASS-ABILITIES-AND-KNOWLEDGE-COMPATIBILITY-058/r058e/inventory058.tsv.gz`. SHA-256 архива `e43c2fb49e38eea9f8f707ccd68bdcf6da2b71415561d051e48f3b7c53dd1999`, исходного TSV `e8e979985a664e3376c24b8bcc3884a066050e593f6aa3cfa842e476bccb8f2f`.

## D2 / K1. Модель и нативная законность

058 использует `PhantomSkillInventory`, stock capture и штатный `PhantomTacticalDecision` с owned dispatch. Модель сравнивает прямое действие и utility на одинаковых случайных блоках. Оценивает дефицит HP, реальные HP/MP, защиту в окне ответного удара, контроль движения и атаки и полезность с учётом фактических затрат SS/SPS/BSS. Самонаведение `ONE` проходит штатные нативные условия, а текущий боевой NPC остаётся отдельной целью. При смене контекста нативный guard повторно проверяет приобретённый ранг, ресурс, состояние, дальность и условия навыка. Внутри боевого тика используется ограниченный поиск по immutable поколению.

Типизированные отказы сохраняют unsupported periodic, sleep/mute, party/area, души и заряды, неподтверждённые многоударные действия, чужие цели, шоты и состояния вне допустимой сцены. Входящий бой моделирует обычную физическую атаку и движение NPC. Активное чтение заклинания NPC и находящаяся в полёте атака имеют отдельные отказы. Для воспроизводимости автономный stock capture фиксирует дневной контекст. Первый пробный запуск выявил изменение hit chance с 860 до 774 при переходе игрового времени и остановился после 11 ячеек. Живой advisor учитывает текущее состояние.

## D2 / K2. Совместимость предыдущих публикаций

Общий reviewed registry связывает точное замыкание классов модели, game-code identity, полный JAR, исходные proof и артефакты публикации. Для 057 совместимость больше не зависит только от совпадения текущего полного JAR с прежним. Проверены прежний конфигурационный reader и отбрасывание неверного pin, модели, JAR, данных, terminal и устаревшего поколения перед dispatch.

| Источник | Строки | Индекс / checkpoint | Terminal proof / approved plan |
| --- | ---: | --- | --- |
| 049 | 423 | `46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd` | `aae279f39345879ab79b235ae9d3bfaffe590a8d39b4554fb8aad7dbbdeea914` |
| 054 | 1 520 | `3557b78217511c0f843984261d408bff825d8a1922b986d157c4b1ac329850ee` | `b5870f9f9970bd231b56937554ad86025c11d43ce481d0b728709622a2c9185b` |
| 055 | 14 | `3d58e1cc3e7fe50dec0eac4e2679a6923be31c01c44dfd8ffe084868a085d967` | `127e0dd59bafc8aad0aeadc9c07f6d858bbd2f7015f3666e5cd05615e86620dc` |
| 056 | 855 | `e4fec3c75e5019da1407d7c20bfbd6956b640a06ccafee47ccc73b4ac55d9cc0` | `68f3a20553acf6bf0112e2c1533bda6adf97ca1b9be0dfc37160c83532f163f9` |
| 057 | 1 073 | `3d208a3d0720bee90facdc3eb530f61dffa3dd8ad01ed0786dc543429b582a44` | `e57522026f32aa35777fa8f5a80c3cce2b81dd263cbdc8b9925977ec2f565015` |

Пины планов 056 `08a121a8673938e9a3533944ea6881d8f2360364b9bf81d8d84f8fdc1f953075` и 057 `a5c690806cd1dbf02eece146cf8ed2e341a0355433974143070bb9c6daea7ec5`. Холодные counts, ключи, хеши строк и proof совпали на новом JAR. Ограниченные deterministic replay 049/056/057 обработали 48/128/6 сцен, итоговые SHA-256 соответственно `a3338c5b17ba53c8f3807ee8cf251f6cb03198bedf1e0bd4eb76a2ea7917f15f`, `7fa4c15e6b21c47ce13650bda035dd952270bf137d6f273f3f586c05bb96ca2d`, `c7064304410e49a057f6e9a9fe2146111ec61d5891d8702db4227596a5981665`. SHA-256 реестра `39c9321652b15086adba86d5dd63fba5daab00faca1ad52972af8b98e92ffea6`. Прежние курсы не запускались заново.

## D3 / K3. План, paired proof и проверка курса

Операционный план содержит 4 571 ячейку и 2 982 точные пары у 82 профессий. Среди прежних 1 289 пробелов в план попали 1 082 пары, у 115 итог `NO_CANONICAL_UTILITY_RANK`, у 92 итог `SCENE_ADMISSION_REFUSED`. На полном знаменателе 4 271 пары соответствующие числа составляют 2 982, 1 069 и 220. Учтены 42 свежих контекста спроса. Строки `P` и `C` в `coverage.tsv` дают разрез по профессиям, уровням и сценам, точные `skillId:rank:kind` сверяются с инвентарём.

| Категория | Ячеек с допустимой альтернативой |
| --- | ---: |
| HEAL | 2 699 |
| DRAIN | 2 618 |
| MANA | 834 |
| DEFENSE | 1 238 |
| STUN | 167 |
| ROOT | 743 |
| DAMAGE_STUN | 1 240 |
| STAT_DEBUFF | 1 604 |

У ячейки может быть несколько альтернатив. В плане есть реальные варианты SS, SPS и BSS. Максимум по плану 292 544 paired блока. Общие лимиты 24 часа, 4–6 workers в Bartz, 65 536 ячеек, 4 194 304 блоков, 64 блока на ячейку, 128 MiB резерва публикации. План запечатывает публичный Ed25519 ключ. Проверяются подписи запуска, контрольных точек и объявления перед загрузкой. Негативные тесты отклонили подмену согласованной цепочки, категории эффекта и поколения. Закрытая ячейка и qualified строка отражают разные наблюдения.

DB-free fixture включал 96 ячеек, 64 пары, 54 прежних пробела, 16 профессий и восемь групп эффектов. Штатный `Stop` после 53 закрытых ячеек и 3 136 блоков, холодный `Verify` и повторный `Start` с четырьмя workers сохранили исходный дедлайн. Итог 5 888 блоков, 6 `PREFERRED`, 60 `EQUIVALENT`, 30 `BUDGET_INCONCLUSIVE`, 6 qualified строк, из них 5 utility. Победитель защитного контекста `110:1` подтвердился на 16/16 блоках, доказательство для одного и четырёх workers побайтово одинаковое, SHA-256 `dd6367d1d5254dac3caeec5d0beaf4a0357010d422fee90f955c72f4b4cbcda8`. Fixture terminal `8f30f93c1bc159e03df5e657e87ba04f42276ef69f4fb05a1f5304157474e07d`, index `0d8b795582608032ffa58aa14bfd513b78a4e5442f2bcf66ffea8b87667ac696`.

## D4 / K4. Фактические эффекты

| Нативный навык | DB-free receipt |
| --- | --- |
| `1011:3` HEAL, ONE | Себе +20 HP, −14 MP. HP противника не меняется. При отзыве после начала MP −3, лечебный эффект отсутствует. |
| `1216:1` HEAL, SELF | +20 HP, −9 MP. При полном HP восстановление равно нулю. |
| `1090:1` DRAIN | Противник −72 HP, себе +57,6 HP, −27 MP. BSS 2→1→0. Неуязвимость цели блокирует оба изменения HP. |
| `110:1` DEFENSE | +1 800 PDef, +1 620 MDef, окно 30 с. Из квалифицированного terminal совет прошёл recheck и обычный owned self dispatch, дал +1 800 PDef и −10 MP. Противник сохранил HP. Отозванное поколение отказано. |
| `92:3` STUN и `1201:3` ROOT | STUN 9 с, −10 MP. ROOT 30 с, −23 MP. Урон отсутствует. |
| `100:3` DAMAGE_STUN | Реальный урон и stun на одном impact, нативное списание SS. |
| `417:1` MANA | −318 HP, +14 MP до cap. Незаконный self target для `1013` отклонён. |

Проверки использовали реальные `Player/Monster/Skill`, штатные обработчики и получателей. Предупреждения о недоступности необязательных DB-чтений при конструировании не сопровождались запуском JDBC pool. Нативные регрессии 049/051/055 c предшествующей интегрированной сборкой дали 175 HP потери цели, 20 receipts без hot-path чтений и 62 HP потери цели с цепочкой SS 2→1→0. На финальной подписанной сборке 057 подтвердил реальное ranged ammo 3→0, bow −19 HP с промахами, crossbow −652,5 HP, SPS/BSS 89/141 и −15 MP. Для 054 на подписанной сборке исходный разовый тест дважды отклонил сменившийся снимок до dispatch. Повтор в scratch вызвал тот же штатный `Choice.current()` и получил нативный receipt на второй попытке, −30 HP и SS 4→3, проверки OFF/SHADOW/ADVISE дали 3/3/0. Для 058 положительный learned dispatch подтверждён финальным подписанным JAR. Изолированная DB-free проверка использовала точную verified привязку и контролируемый дневной контекст.

## D5 / K5. Изоляция и поставка

Сборка JDK 25.0.4.1, Ant 1.10.17, PowerShell 7.7. Ant055 отклонил выход за канонический build root, exit 1 в отрицательном тесте. Изолированные `ant -f build.xml jar compile-tests combat-trainer` и финальная сборка подписанного runner `ant -f build.xml jar combat-trainer` завершились с кодом 0. `jar --validate --file <jar>` дал exit 0 для обоих серверных JAR и trainer. Проверка правил owners, 38 PASS. Общий DB-target не запускался. Хеши живых GS, LS и BUILD_INFO до и после изолированной сборки совпали. Owner WIP исключён из сборки точными baseline blobs разрешённых путей.

| SHA-256 поставки | Значение |
| --- | --- |
| GameServer.jar / TrainerCore.jar | `ca274d749ae5cb2e3e6d2812f2b2148a91e6413a0b6194e70f0ac0f30deebe67` |
| Game code | `4186fba97386228ad24e3358f223f294d7ba506ca901d07236948f5c7b603b52` |
| PhantomCombatTrainer.jar | `7ed7001dcfdd1f7311c377dbc4d1391198782fac03af64a47fc46028a080e679` |
| Предыдущий GameServer.jar | `7cf03b17396c688c228fd9189e586526e35d5227271a52943f0f5d428551c61e` |
| LoginServer.jar до и после | `e30a5cae1536134d5f266fd91cdea1da4bfd9df5002431a16ac0ea9bb9a4b501` |
| java.cfg | `cdbbd1074cdddbc8777fe5585a801502e67f8acceb2952e6365ea8fdc1344dca` |
| BUILD_INFO.json | `8154f938324513554f939466c624abbf52ad8bea3eb43401879a02665bc88b92` |
| config-hashes.json | `46afe81da5448561f747ee3c5860de5ef7183710a2fa1b906cd830c89a64f43d` |
| Утверждённый план 058 | `4ae8413dc1dbd9c73a4d999548808cc45d298d5d157a596d7e87912bc5695e64` |
| Coverage 058 | `f49f971baa039e3dc091adbf411fcf03037a6a9d10aaffda0829ab30842377d2` |
| Manifest 058 | `e82de88522548ba9535210513088501faa56e7130fd309664680b140341d778a` |

## D5 / K6. Живой Bartz и завершение курса

`STOPGS.cmd` один раз остановил GS PID 5340, start ticks 639321581007298667, с подтверждением `STORE and knowledge flush confirmed` и кодом 0. До файловой записи первый preflight установки остановился на неверном пути manifest. Повтор с фактическим путём обновил только проверенные GS JAR, java.cfg, BUILD_INFO, операторский config pin и добавил reviewed registry и runner/corpus 058. Один `STARTGS.cmd` вернул код 0, `STATUS.cmd` подтвердил GS PID 7968, start ticks 639321643964400868, порт 7777 и boot `001dab47-4d96-421e-adc8-71979029c8f8`. LS PID 34224, start ticks 639321087506012215, и MariaDB PID 19068, start ticks 639320775902546959, продолжили работу. Сверка SQL выполнялась через read-only census на loopback 33331. Config DEDICATED с целевыми 128 обычными и 32 scouts, общий cap 160.

Census до и после совпал по 5 000 READY, 24 INCONSISTENT и 200 durable магазинам. Профиль 7 сохранил состояние offline, revision 9441, EXP 141 343, SP 6 875, HP 272, MP 280 и SHA-256 `00bd631a0a523c9bc4bd835444ac94e4b3adf826e5d39bb0dc3f9a1c5d6dfbbb`. Все 203 Geo-файла совпали по длине и SHA-256 с исходным manifest `e8707fa32f260f1db3f12aa72359252f4dd2c3ca1bef49fd521eb2f693bde2bb`. GS подтвердил режим `NATIVE`, lineage `6d74966b-f42a-48e3-b03f-f1ef20e1620d`, V2 revision 445, V1 revision 3161, 688 нативных receipts и пустую очередь на контрольных снимках. Прежние поколения вернулись в `VERIFIED` с данными из таблицы K2. На новом GS 058 сначала зафиксирован `WAITING_FOR_APPROVED_COURSE` с утверждённым планом.

Курс стартовал 6 декабря в 16:35:42 EET с четырьмя workers и допустимым расширением до шести. Дедлайн подписанного запуска — 7 декабря в 16:35:42 EET. Зафиксированы два durable checkpoint.

| Ячейки | Блоки | Сегмент | SHA-256 сегмента |
| ---: | ---: | --- | --- |
| 2 866 | 180 208 | `02865.tsv` | `b044481653fa1efd05bca4ca655ae734b7a910afda1e5b7145278801a62a2f93` |
| 4 038 | 254 224 | `04037.tsv` | `6446890934196f18f806bc40170bd24e946b6397c271c813da7ca1ec6c1bec44` |

Первый worker PID 37596 завершился при атомарной замене файла статуса. Прямое чтение PowerShell совпало с заменой по времени и удерживало дескриптор. Терминала тогда не было. Штатный `Start` с тем же утверждённым планом запустил PID 30320, сохранив подписанный запуск, исходный дедлайн и оба хеша. Для дальнейших чтений применялся штатный `Status` с Windows share-delete.

`COURSE_COMPLETE` в 16:38:50 EET. Закрыта 4 571 ячейка и 288 240 блоков, оставшихся ячеек 0. Из 157 `PREFERRED`, 4 182 `EQUIVALENT` и 232 `BUDGET_INCONCLUSIVE` опубликованы 157 qualified строк у 22 профессий и 134 точных пар уровней 1–62. Из 340 разных utility skill/rank/category в плане у восьми появились qualified utility-строки. Из 157 строк 126 относятся к DEFENSE, 22 к DAMAGE_STUN, 2 к DRAIN и 7 к DIRECT_DAMAGE. Utility-строки охватили 128 пар, в том числе 16 прежних пробелов с 17 строками. HEAL, MANA, STUN, ROOT и STAT_DEBUFF остались допустимыми альтернативами без qualified победителя в этом производственном terminal.

Холодный `Verify` завершился с кодом 0, `terminal=8a50373fa735282602572212388a3f72ef589b20d9d3870b1ad216e42a4b174b`, `index=b449b8381e108d4ca8dfb738a13f7dc498dc64084b0371bcdf26c4dca9ee5454`. Предупреждение финализации вызвано неинициализированным `SCHEDULED_POOL` в DB-free процессе. Тот же GS PID 7968 автоматически загрузил эти hashes с 157 строками, `utilitySim058.state=VERIFIED`. Счётчики живого применения 058 `exact=0`, `submitted=0` на проверенном снимке. `LIVE_NOT_OBSERVED`. Оба процесса курса завершились, GS, LS и MariaDB продолжили работу.

## D6 / K7. Публикация, команды и уборка

Итог **FULL_IMPLEMENTED_TERMINAL**. Computer Use, MAIN3308, Attach, HotSwap, force и команды записи в SQL не использовались. 059 не начиналась.

Основные операторские команды. `$p` — путь к модулю HighFive, `$dist` — его `dist`, `$pin` — утверждённый план из таблицы K5. Для 056 и 057 использованы те же действия `Status` и последовательный `Verify` с их собственными пинами.

```powershell
& "$dist/STATUS.cmd"
& "$dist/STOPGS.cmd"
& "$dist/STARTGS.cmd"
pwsh -NoProfile -File "$p/tools/phantom-runtime/BartzCombatTraining058.ps1" Start -RuntimeRoot $dist -ApprovedPlan $pin -Workers 4 -MaximumWorkers 6
pwsh -NoProfile -File "$p/tools/phantom-runtime/BartzCombatTraining058.ps1" Status -RuntimeRoot $dist
pwsh -NoProfile -File "$p/tools/phantom-runtime/BartzCombatTraining058.ps1" Verify -RuntimeRoot $dist -ApprovedPlan $pin
```

`BartzNightCensus.java` запускался в режиме `safety049` с точными GameServer.jar, MySQL connector, SHA живого Database.ini и аттестованным datadir через read-only snapshot. DB-free Java проверки запускались с изолированными `tests`, `GameServer.jar`, `PhantomCombatTrainer.jar` и разрешёнными зависимостями. Точки входа — `CombatTraining058InventoryChecks`, `PhantomSoloUtility058Checks`, `PhantomReserveCompatibility057Checks`, `PhantomReserveCompatibility057ReviewChecks`, `PhantomSimCompatibility054Checks`, `PhantomPickup109Checks` с маршрутом 058 и штатными нативными маршрутами прежних версий.

Git использовался по разрешению `LIVE_AND_GIT.md` для проверки baseline и публикации двух точных наборов (36 путей исходников и этот отчёт). `$files` — точный список соответствующего коммита. Вызовы scoped status/ls-tree/проверки имён применялись для исключения owner WIP и проверки фактического содержимого shadow.

```powershell
git rev-parse --show-toplevel HEAD
git symbolic-ref --short HEAD
git worktree list
git for-each-ref --format='%(refname) %(objectname)' refs/heads/feature/phantom-world refs/remotes/origin/feature/phantom-world
git status --short --untracked-files=normal
git status --short --untracked-files=all -- $files
git ls-tree -r HEAD -- $files
git ls-tree -r e4a0d29d1f66b91094dc55d7a72abe287cadd00f -- $files
git fetch origin
git merge-base --is-ancestor e4a0d29d1f66b91094dc55d7a72abe287cadd00f HEAD
git diff --name-only e4a0d29d1f66b91094dc55d7a72abe287cadd00f HEAD
git -c core.whitespace=cr-at-eol diff --check -- $files
git add -- $files
git -c core.whitespace=cr-at-eol diff --cached --check -- $files
git diff --cached --name-only
git commit --only -m 'feat(phantom): add signed solo utility course 058' -- $files
git commit --only -m 'docs(phantom): report solo utility course 058' -- $files
git push origin HEAD:refs/heads/feature/phantom-world
git ls-remote --exit-code origin refs/heads/feature/phantom-world
```

Независимый `ls-remote` после исходников подтвердил `8790540b80a165d7f97f3b32ba6767687a075bdc`. После публикации отчёта применяется повторный независимый `ls-remote` для точного сравнения с локальным HEAD. Среда и её данные остаются в `dist`, за пределами списка публикации.

- Mojibake-маркеры в изменённых файлах проверены отдельно полным набором AGENTS.md.
- Escaped Cyrillic и XML escaped Cyrillic в изменённых файлах проверены отдельным поиском.

Scratch `D:/Temp/Codex/PhantomWorld/PHANTOM-SOLO-CLASS-ABILITIES-AND-KNOWLEDGE-COMPATIBILITY-058`. На момент уборки собственные `r058a`, `r058f`, `r058s`, `r058p` занимали 374 933 160 байт (357,6 MiB). Удалены после проверки маркеров владения, канонических путей, reparse points, живых процессов и эксклюзивного открытия файлов. В составе очищенного scratch были четыре проверенные временные rollback копии объёмом 14 122 216 байт. Сохранены только полный сжатый rank inventory 915 132 байта и маркер 305 байт для ручной приёмки. Активны GS 7968, LS 34224, MariaDB 19068. Временных тестовых процессов, SQL, постоянных backup и cleanup-блокеров нет. Авторитетные план, терминал, proof segments и публикация FOLLOW остались в `dist`. До проверки terminal и уборки прошло около 79 минут.

### Точный набор исходников и тестов

Пути относительно `L2J_Mobius_CT_2.6_HighFive/`.

- `java/org/l2jmobius/gameserver/model/actor/Player.java`
- `java/org/l2jmobius/gameserver/model/effects/AbstractEffect.java`
- `java/org/l2jmobius/gameserver/model/stats/Formulas.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/L2jCombatBackend.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomAreaControl131.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomNativeCombatAdvisor.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomPaidSimAdvisor.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCompatibility057.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCourse056.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomSimCompatibility052.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomTacticalDecision.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomPublishedModelCompatibility.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomSoloUtility058.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityAdvisor058.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityCourse058.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityProjection058.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityRollout058.java`
- `test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCompatibility057Checks.java`
- `test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomReserveCompatibility057ReviewChecks.java`
- `test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomSoloUtility058Checks.java`
- `test/java/org/l2jmobius/gameserver/phantoms/player/PhantomPickup109Checks.java`
- `test/java/org/l2jmobius/gameserver/phantoms/player/PhantomUtilityNative058Checks.java`
- `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/CombatTraining058Course.java`
- `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/CombatTraining058Inventory.java`
- `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/CombatTraining058InventoryChecks.java`
- `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/CombatTraining058Plan.java`
- `tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/player/StockCombatTrainingCapture.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatStockLoadout.java`
- `java/org/l2jmobius/gameserver/phantoms/combat/PhantomCombatScalarTraining.java`
- `java/org/l2jmobius/gameserver/phantoms/background/PhantomVisibleAutoPlay.java`
- `java/org/l2jmobius/gameserver/taskmanagers/AutoUseTaskManager.java`
- `java/org/l2jmobius/gameserver/taskmanagers/AutoPlayTaskManager.java`
- `test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomUtilityNativeAdvice058Checks.java`
- `test/java/org/l2jmobius/gameserver/phantoms/combat/PhantomSimCompatibility054Checks.java`
- `tools/phantom-runtime/BartzCombatTraining056.ps1`
- `tools/phantom-runtime/BartzCombatTraining058.ps1`
