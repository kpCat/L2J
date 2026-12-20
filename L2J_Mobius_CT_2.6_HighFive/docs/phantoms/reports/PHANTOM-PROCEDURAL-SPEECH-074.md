# PHANTOM-PROCEDURAL-SPEECH-074 · Набор в пати

20.12.2026 · **SUCCESS / NO_DEPLOY** на изолированном пути. LIVE_NOT_OBSERVED · OPENAI_LIVE_NOT_RUN · OWNER_REVIEW_PENDING.
Внешних запросов к моделям 0, расход 0 USD. GUI, Visual Studio Designer round-trip и игровые процессы не запускались. Следующий Goal не начат.

## K0 · Входы и границы

H = `L2J_Mobius_CT_2.6_HighFive`, D = `H/docs/phantoms`, P = `H/java/org/l2jmobius/gameserver/phantoms`, S = `PhantomSemanticStudio`.
T = `PHANTOM-PROCEDURAL-SPEECH-074`, L = `H/.phantom-local/logs/PHANTOM-PROCEDURAL-SPEECH-074` (только локально).
В D/tasks/T прочитаны TASK, CONTEXT, DESIGN, ACCEPTANCE, LIVE_AND_GIT, GOAL, READ_SET и SOURCE_MAP. Сверены 8/8 размеров и SHA-256 по MANIFEST.json, ветка, репозиторий, разрешения и база.
Из READ_SET использованы AGENTS.md, H/Agents.md, разделы разговоров и ролей PHANTOM_DEVELOPMENT_MASTER_PLAN,
D/{CODEX_WORKFLOW_CONTRACT,TASK_PACKAGE_STANDARD,PHANTOM_CODEX_EFFICIENCY_STANDARD,PHANTOM_CURRENT_STATUS}, D/reports/PHANTOM-SEMANTIC-PLATFORM-095,
S/{AGENTS,README_RU}, Core/OpenAiResponsesClient и P/conversation/PhantomConversationService.
Дополнительно по связанным символам просмотрены README, S/docs/DESIGN_RU, Directory.Build.props, проекты Core/WinForms/Tests,
MainForm, OpenAiCampaignForm, V4Workspace, PathSafety, OpenAiSpendLedger, KeyVault и тесты для пути записи и оплаты.
В H проверены build.xml, AntBuildPaths, OwnerConfig и OwnerProfileVerifier для изоляции, PhantomSystem, PhantomPlayersConfig,
ChatObservationService, ContextPort, Conversation Store/Model/Codec/Execution, Personal, Humanized/v4, Semantic, Social, Party backend, RoleMatcher,
PartyMatchRoom и MaterializationService для маршрута и владельцев фактов. Отдельной карты паттернов не найдено.
Начальный поиск имён оказался шире нужного, включая имена learned. В закрытые каталоги 059/060/060-r2 не входил, активные данные не копировал.
Исключение по объёму согласовано для одной цепочки из двух компонентов, 28 файлов кода, примеров и тестов плюс этот отчёт.

GitHub kpCat/L2J, feature/phantom-world, локальная и удалённая база `a4fa808b205d89f1746d4d4a03ebfef72ccc774a`.
После 073 до базы ровно 22 коммита, 42 файла, без изменений Studio и Conversation. Чужие изменения Академии, механик и компилятора сохранены.
К публикации GitHub и HEAD продвинулись до `877cc4c8a5b008b6145af79e43ada6bbbbed7604`. Проверены ancestry, log и diff ещё двух коммитов, 14 файлов про бой и Академию, пересечений с 29 путями нет.
Рабочий каталог уже содержал WIP. Исходники для сборки взяты адресно из Git с наложением только своих файлов. Никаких действий с Академией 072, георазведкой и MariaDB.
В локальном агрегате штатного CLI stats 17 707 v4, 5 650 semantic-v4, внутренних дублей по нормализации чтения не выявлено.
Выделить отдельно заявленные 16 174 добавления по этим итогам нельзя. Частные записи не использованы для испытаний или экспорта.
Для сравнения выбран штатный v3 с custom=false, без дополнительного PWV4/1. Результат нельзя переносить на личный набор владельца.
До подбора словаря зафиксирован H/test/resources/T/holdout.tsv, SHA-256 `7603b2ead5171bf0229c387ecc68b883611362ff41eff1c1d07df6e5a18e1d47`.
Прежнее планирование через тестовый порт хранения дало 28/28 no_response.unsupported, текст «Поддерживаемый ответ не определён.».
Сопоставлены ввод и текст всех ходов base.tsv и off.tsv, расхождений 0.

## D1–D3 · Редактор и K1–K2

1. В настройках Studio открыть «Речь пати…» и через «Открыть…» выбрать [party.ru.txt](../semantic/speech/party.ru.txt). Править можно вручную.
2. PWS/1 использует UTF-8 и LF. Три роли задают именительный, винительный и алиасы. Строка `part|ask.base|ASK|any|any|Ты кем? {need}|editor` задаёт ID, смысл, голос, знакомство, текст и источник. Для знакомых есть friend, для модели сохраняется префикс и SHA запроса.
3. ASK и REFUSE ссылаются на один NEED, тот принимает только {nom} либо {acc}. SPOTS принимает {places}. Для каждого смысла обязателен общий вариант. Вложенных ссылок и исполняемых выражений нет.
4. «Проверить и сохранить» записывает весь валидный черновик во внешний workspace/speech. «Черновик» возвращает сохранённую версию. Проверить строки, реальные падежи, обещания и тон. «Одобрить…» привязывает решение к конкретным байтам, схеме и словарю. Изменение требует нового решения.
5. «Экспорт» создаёт отдельный proposal-<SHA256>.pws с хешами исходника и словаря. Для просмотра результатов A открыть исходный пример и через «Сравнить с Java…» выбрать L/compare.txt с соответствующим заголовком. Это проверка связи с версией, доверять следует файлу своего оператора.
6. K1 пройден в новом workspace. Проверены повтор импорта, неизвестная роль, отсутствие аргумента, дубль ID, ссылка, команда, цикл, управление, алиас и выход за каталог. Отказ оставлял прежний черновик. Исправление и повторное решение имитировались только в TEST_REVIEW. Проверены привязки кнопок и статический Designer.

### Будущий пилот только по отдельному решению владельца

Один ID ask.base, «Задание и смета», 2048 токенов выхода, вход с запасом до 5278. Подтверждение платного запроса отдельно от ревью.
Standard для короткого контекста сверен 20.12.2026 по страницам [Sol](https://developers.openai.com/api/docs/models/gpt-6.2-sol) и [Astra](https://developers.openai.com/api/docs/models/gpt-6.3-astra). В USD за миллион указаны вход, кеш, запись 30 мин, запись 12 ч и выход.

| Модель | Тариф | Резерв примера | Тест 4000 + 2000 |
|---|---|---:|---:|
| gpt-6.2-sol medium | 2 / 0,10 / 2,50 / 5 / 10 | 0,04687 | 0,028 |
| gpt-6.3-astra high | 8 / 0,40 / 10 / 20 / 40 | 0,18748 | 0,112 |

Оба вместе до 0,23435 USD. Реальный баланс неизвестен. По умолчанию «Выделено» равно 0. На пилот и сутки до 2 USD, запас 1 USD, учитываются списания и незакрытые резервы.
При 0,10 USD на запрос для Astra даже верхняя оценка входа превышает лимит. Для этого примера нужен явно выбранный лимит от 0,18748 USD, например 0,20. В тесте вымышленные 3 USD и 0,50 на запрос. Пользовательские лимиты не менялись.
При отдельном запуске проверить модель, рассуждение и лимиты, подтвердить один платный запрос сохранённым ключом. Для Sol доступны low, medium, high. Для Astra зафиксирован high.
Responses API получает краткое задание и строгую схему ID/текста, store=false, без tools. Ключ только в платном пути. Ответ остаётся предложением, его надо проверить и сохранить вручную.
Общий OpenAiSpendLedger блокирует параллельного исполнителя. Журнал speech фиксирует PREPARED до резерва, ISSUED до отправки, затем результат. Неопределённая стоимость сохраняет резерв.
После отмены или перезапуска открыть тот же исходник, ID, модель, усилие и лимит выхода. «Восстановить ответ без сети» возвращает готовый черновик либо статус. Повторной отправки для ISSUED нет.
K2 прошёл через настоящий клиент с фиктивным ключом и HTTP-обработчиком. Девять имитаций POST, две успешные модели, reasoning перед output_text, выход посчитан однократно, кейс кеша 0,0296 USD.
Проверены недопустимые пары, цена в хеше, отсутствие подтверждения, лимиты, отказ, 429, обрыв, неполный JSON, ID, дрейф модели, пропажа usage, отмена, восстановление и отсутствие двойной оплаты. Старые кампании не запускались.

## D4–D5 · Java и K3–K6

В PhantomSystem добавлена загрузка только при старте. EnablePhantomPartySpeech по умолчанию выключен и требует Humanized.
При отдельном решении об установке ожидается data/phantoms/conversation/speech/party.pws относительно DATAPACK_ROOT. Горячей замены нет.
Откат для будущего оператора — выключить флаг либо вернуть проверенную A при штатном старте. Сейчас конфиги и данные не менялись.
При OFF, отсутствии или ошибке всего пакета остаётся старый путь. Форматы v3 и PWV4/1 не менялись.

K3. Studio повторно экспортировала A с побайтной сверкой. В B после повторного ревью изменён только need.one, «нужен {nom}» → «очень нужен {nom}».
SHA-256 физического файла, результата Studio и заголовка отдельного Java-прогона совпали для каждой версии.

- A `d3424d4fddf404eefdabb63a7fec4cf55d54ab33758894794f2318d6af7e407f`
- B `683d870932e98d5c365ebb5f13a2a6df776fdcb04d6c7c7c4d040d2ad55bdb7a`
- Словарь `b94369150bfacf6cc49bb0e660f34314bf97c23e9352330d4b5a17146afd6f27`

На одних классах изменены только ходы 2.2, 3.1, 5.2, 9.2, 10.2. Контроль 1.1 и остальные 22 неизменны.
A.tsv и rollback.tsv в свежих JVM совпали побайтно, SHA-256 `de3563d1141b6a0d26239d20f3537084a8ce65d00dbc4193b9db580211694727`.
Отвергнуты отсутствующий файл, подмена текста, версия, потеря тела, неверный словарь, цикл и команда. Проверены fallback и отказ от частичной активации.

K4. ChatObservationService → onDelivered → выбор одного адресата → Semantic, cooldown, Social и support → humanizedStep на отклонённом вводе → ConversationSession → handoff → ExecutionCodec → dispatchChecked.
Условие — точный WHISPER от CLIENT_CHAT с реальным character.object и без текущего функционального уточнения. Сохраняется приоритет команды, поддержка и подавление.
Существующий нормализатор даёт токены и алиасы. Отличаются направление приглашения, SELF, OTHER, NEGATED, QUESTION и UNCERTAIN. Роль со слов игрока не подтверждает способности.
PartySpeechFacts.live читает текущего лидера и группу через Party backend и observation lease. Для набора требуется открытая комната Party Matching этого лидера и распознанный заголовок вроде «каты + хил» либо «каты + хил и дд».
Вместимость пати 9. Вакансии проверяет PhantomPartyRoleMatcher на снимках способностей, запрос дд консервативно сопоставляется с damage.ranged. Комнаты и группы код не создаёт. Без подтверждения, при устаревании или конфликте фактов возможны только неопределённость или молчание.
Профиль, канал и собеседник ограничивают сессию. До 512 профилей × 8 сессий по каталогу. Вопрос живёт менее пяти логических минут, только после подтверждения доставки адресату.
В памяти сохраняются поколение, группа, факты и идентификаторы формы, без сырого входа. Перезагрузка или вытеснение сбрасывают вопрос. Байты прежней сессии читаются как раньше.
После успешного CAS в кэше остаётся временная квитанция. В ExecutionCodec в конец списка аргументов добавлен speech.guard. Перед отправкой проверяются план, текст, поколение, срок, состав и состояние владельца, захват однократный. Отложенный план без квитанции отменяется.
Это повторное чтение непосредственно перед вызовом порта, без блокировки Party на время отправки. Оно не гарантирует неизменность мира после проверки. Инвайта, резерва места и мутации Party нет.
В операторском тесте подменены внешние снимки, хранение с контролем версии и конечная отправка. Использованы настоящие типы, кодеки, matcher, Social и участок dispatchChecked. Сетевой обработчик игры, SQL и работа живой комнаты не проверялись.

K5. Примеры из seed 740731, обычный шаг между сообщениями одна минута. До изменения в обоих примерах на каждом ходу был текст из K0.

- 1. «В каты возьмёте?» → «А ты кем идёшь? Нам бы хила» (ask.fair + need.three). «я биш» → «О, как раз! Ты где сейчас?» (fit.more).
- 2. Тот же вопрос → «На ком бегаешь? Нам бы хила» (ask.open + need.three). «я не биш, я хавк» → «Не получится, нужен хил» (deny.more + need.one).
- 3–6, 9–12 проверяют чужую роль, вопрос, сомнение, отрицание, исправление и короткий ответ. 7 закрывает место, 8 допускает дд на двух местах. 13 без набора возвращает на втором ходе прежний служебный текст. В 14 после смены группы тишина.

В 28 ходах A получены 26 процедурных ответов, один прежний и одно молчание. Среди 27 текстов 22 различных, 5 повторов сверх первого. В OFF 28 текстов, один различный, 27 повторов.
По трассам и чтению этих 28 ходов A ошибок присвоения роли 0/28, ложных обещаний или утверждений о наборе 0/28, замеченных ошибок согласования и управления 0/27 текстов. Это узкая авторская выборка.
Проверены calm, open, direct, empathetic, связи UNKNOWN и TRUSTED, формы 1, 2, 4, 5, 8 мест, пределы текста, непустые вставки, смена формы и повторяемость. Варианты для знакомых не подразумевают общей истории.
Для оценки открыть L/BLIND.md. В каждой из 14 пар отметить А, Б, ничью или «оба плохи». Только затем открыть L/KEY.tsv, где off — прежний путь, A — предложение. Стороны перемешаны поровну, реплики перенесены без редактирования. Превосходство стиля не установлено.

K6. Пройдены «стой здесь», «бафни меня», запрет hostile, replay, generated social, смена темы, собеседника и канала, истечение, cooldown, отказ доставки, заполнение группы перед отправкой и остановка.
В новом Java-коде нет сетевого клиента, фонового цикла или поиска на диске на сообщение. PWS ≤ 64 КиБ, ≤ 512 записей, ≤ 8 вариантов на корзину, до 4 корзин на часть и 16 попыток сборки, 100 кодовых точек и 240 байт UTF-8.
В reg.tsv на 1000 ASK при 2701 байте проверено 1000 комбинаций за 14,0583 мс, при 9477 байтах с 64 дополнительными UNKNOWN — 1000 за 8,1574 мс. Одинаковый fingerprint 433042064. Это локальное измерение рендера с прогревом JVM, выводов о серверной задержке нет.

## D6 и K7 · Воспроизведение и передача

Из корня отдельного физического дерева R с JDK 25.0.4.1, Ant 1.10.17, SDK 10.0.402. Далее H, S, T, R, A и B обозначают подстановки, A и B — абсолютные пути TEST_REVIEW из runner. R/check5 должен отсутствовать. Все итоговые команды вернули 0.

```powershell
dotnet build .\PhantomSemanticStudio\PhantomSemanticStudio.sln -c Debug --nologo
powershell -NoProfile -ExecutionPolicy Bypass -File .\PhantomSemanticStudio\scripts\Build-Verify.ps1
dotnet S/tests/PhantomSemanticStudio.Tests/bin/Release/net10.0/PhantomSemanticStudio.Tests.dll --PHANTOM-PROCEDURAL-SPEECH-074 R/check5 R/H/docs/phantoms/semantic/speech/party.ru.txt
ant -f H/build.xml compile-tests phantom-conversation-understanding-test phantom-conversation-social-style-test phantom-humanized-goal038-behavior-test phantom-party-role-vacancy-test phantom-semantic-intents-test phantom-conversation-catalog-codec-test phantom-conversation-execution-catalog-codec-test
ant -f H/build.xml compile-tests
```

Studio Debug и Release без ошибок и предупреждений, Build-Verify 122 PASS, 0 FAIL, отдельный runner K1/K2 PASS.
Ant по порядку 2 + 1 + 8 + 14 + 3 + 4 + 5 = 37 PASS. Только режим CATALOG_CODEC тестового ExecutionSuite загружает XML без ненужной инициализации БД, остальные режимы сохранены. Общий verify не запускался.
После уточнения observation lease, трассы и проверок ролей повторно собраны точные исходники compile-tests и пройден операторский маршрут. Пять прежних предупреждений javac в тестах LocalPlay и Scale.
Из R/H в отдельных JVM выполнить команду ниже с хвостами `A R` (reg), без хвоста (off), `A`, `B`, `A` (rollback). Сохранить stdout каждого запуска отдельно в UTF-8.

```powershell
java -XX:ActiveProcessorCount=3 "-Dstdout.encoding=UTF-8" "-Dstderr.encoding=UTF-8" -cp "../build/bin;../build/phantom-test/bin;dist/libs/*" org.l2jmobius.tests.phantoms.PhantomProceduralSpeech074 test/resources/T/holdout.tsv A R
```

Сверить заголовок с Get-FileHash экспорта, сравнить строки по порядку с учётом ID need.one, проверить равенство A и отката. В reg есть также итог и два замера.
В конце из R выполнено `ant -f H/build.xml jar`. guard-build-paths активен, OwnerConfig Apply проверил 70 файлов без изменений, OwnerProfile 38 PASS.
В этом build.xml jar заканчивается в R/build/dist, копии серверных JAR в R/H/dist/libs отсутствуют. Ниже SHA-256 первой сборки на базе a4fa808b.

- GameServer.jar `e9ed3123774a4cdc7e8c38f7a9d879482f6ce6074de18272871c67aa63cdf0e8`
- LoginServer.jar `74ae4ff9a8e389d5cfa7f0553b5154529e43162d0825fdb6ec9c32be61b275c9`
- DatabaseInstaller.jar `0f649542ec6f6ac3a34e0d12c4f3d5747b5689fbe3e1ba75e6441c7646542100`

В промежуточной диагностике исправлены кодировка вывода, путь журнала, регистр контрольного хеша фикстуры, предупреждение nullable и приветствие на втором ходу. Отрицательные пробы не засчитывались за итоговые прогоны.
Все 28 входов совпали по SHA-256 с проверенным деревом. Рабочие GameServer.jar, LoginServer.jar, BUILD_INFO.json, game/java.cfg и шесть конфигов до и после совпали. dist/java.cfg отсутствовал оба раза. PSS003/PSS008 и их закреплённые проверки не менялись.
После смены родителя на 877cc4c8 в новом R повторены `dotnet build S/tests/PhantomSemanticStudio.Tests/PhantomSemanticStudio.Tests.csproj -c Release --nologo`, адресный runner, compile-tests, оператор A R и jar, все коды 0. Совпали 28 исходников, оба экспорта, 28 ходов с трассами и защита dist.
Итоговые SHA-256 на 877cc4c8 — `DatabaseInstaller.jar EA902048F0A485168E6A71CB72C448AA18385B643F738F38CD0223F096E12ECE`, `GameServer.jar E3DC74E13C2FF4922354BE6EAA881CF7C4EDB4B993D8277C20F94F12AA9242E0`, `LoginServer.jar 77036003E9AFC89A96744EE88AD034C5471B455E282A076F2A5B608A786BAD7D`.
Под `D:\Temp\Codex\PhantomWorld\PHANTOM-PROCEDURAL-SPEECH-074` последовательно удалены r740731 (13 798 файлов, 460 260 092 байта) и r740732 (13 312 файлов, 266 207 141 байт). Проверены маркеры, пути, отсутствие ссылок, процессов и открытых файлов. Активных процессов задачи, backup и блокеров очистки нет.
В L для оценки и аудита оставлены BLIND.md, KEY.tsv, compare.txt, holdout/base/off/A/B/rollback/reg/reg2.tsv, protected-before/after.txt, gates.txt, SCOPE.txt и квитанция публикации. Пакеты, бинарники и локальные результаты в Git не входят.
Срез Goal при повторной сверке — 404 010 токенов и 2316 с по счётчику, без заключительной публикации. Превышение ориентира 400 тыс. связано с проверкой нового родителя. Это не расход генератора Studio.

### Git и кодировка
Команды разрешены владельцем и LIVE_AND_GIT. BASE — полный SHA базы выше. FILES — точные пути L/SCOPE.txt, до добавления отчёта использовалось соответствующее подмножество. INPUTS — адресные исходники и статические ресурсы для R.
Проверены mojibake-маркеры в изменённых файлах, совпадений нет.
Проверены escaped Cyrillic в изменённых файлах, совпадений нет. Отдельно проверены XML-сущности кириллицы, совпадений нет. Код 1 у каждого rg означает отсутствие совпадений.

```text
git remote get-url origin
git symbolic-ref HEAD
git symbolic-ref --short HEAD
git status -uno --short --branch
git status --short --branch
git fetch origin
git ls-remote --exit-code origin refs/heads/feature/phantom-world
git rev-parse HEAD refs/remotes/origin/feature/phantom-world
git merge-base --is-ancestor BASE HEAD
git merge-base --is-ancestor 2f55d103c0b9c4d63bf0a4e125270ba7e32745d1 HEAD
git log --oneline 2f55d103..HEAD
git diff --stat 2f55d103..HEAD
git ls-tree --name-only HEAD H/dist/libs/ H/dist/game/data/phantoms/ H/tools/
git archive BASE -- INPUTS | tar -xf - -C R
git status --short -- FILES
git diff --stat -- FILES
git diff -- FILES
git diff --check -- FILES
git -c core.whitespace=cr-at-eol diff --check -- FILES
git diff --cached --name-only
git add -- FILES
git diff --cached --check -- FILES
git diff --cached --name-only -- FILES
git diff --cached --stat -- FILES
git commit --only -m "phantom(task-074): add procedural party dialogue and Studio authoring" -- FILES
git rev-parse HEAD
git diff --name-only BASE..HEAD
git push origin HEAD:refs/heads/feature/phantom-world
git ls-remote --exit-code origin refs/heads/feature/phantom-world
```

Сверки до публикации завершились с кодом 0 после повторов. Первые fetch и ls-remote из песочницы вернули 1 и 128, с разрешённым сетевым доступом 0. Первый diff --check выявил CR в добавленных строках PhantomSystem, исправлено адресно.
Удалённая ветка сверяется отдельно перед публикацией и после неё. Итоговые коды, состав и полный SHA общего коммита кода и отчёта фиксируются вне самого коммита в L/PUBLICATION.md и ответе владельцу.
