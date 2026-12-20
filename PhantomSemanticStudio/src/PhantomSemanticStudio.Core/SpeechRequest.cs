using System.Text.Json;
using static PhantomSemanticStudio.Core.V4Rules;

namespace PhantomSemanticStudio.Core;

/// <summary>Single editorial request. The budget confirmation covers the wire bytes, rate card and all local caps.</summary>
public sealed record SpeechRequest(string Model, string Effort, string PartId, int MaxOutput, OpenAiBudget Budget)
{
    public const string Sol = "gpt-6.2-sol";
    public const string Astra = "gpt-6.3-astra";
    private const string Pilot = "party-speech-v1";
    private const string Instructions = "Предложи одну короткую конструкцию на русском для лички в Lineage II. Редактор проверит её. " +
        "Просьба в каты — уточни роль. «Я биш» — слова игрока. «Я не биш», «биш мой друг», «биш нужен?» не подтверждают роль. " +
        "Роли: хил, дд, танк. Пиши разговорно, без команд, ссылок, ников, инвайтов и обещаний. Только текст по схеме.";

    public static string[] Efforts(string model) => model switch
    {
        Sol => ["low", "medium", "high"],
        Astra => ["high"],
        _ => []
    };

    public sealed record Quote(string Hash, string Brief, OpenAiTariff Price, int MaxInput, decimal Reserved, int AffordableOutput);
    private sealed record Receipt(string Id, string State, long? Cost, string? Draft);
    private sealed record Journal(string Job, string QuoteHash, decimal Reserved, Receipt Receipt);

    public Quote Estimate(string source) => Prepare(PartySpeech.Validate(source)).Quote;

    internal string ConfirmationHash(string wireHash, SpeechDraft draft, OpenAiTariff tariff) =>
        Hash(JsonSerializer.SerializeToUtf8Bytes(new { Hash = wireHash, draft.PackageHash, tariff, Budget }));

    private static string JobName(OpenAiPost post, SpeechDraft draft) => "job-" + Hash(Utf8.GetBytes(post.Hash + draft.PackageHash)) + ".json";

    private static Receipt ReadReceipt(PartySpeech store, string name)
    {
        try
        {
            var journal = JsonSerializer.Deserialize<Journal>(ReadBytes(store.Local(name), 512 * 1024), PromptProfiles.CompactJson);
            if (journal?.Job != name || journal.Receipt == null || journal.Reserved <= 0 || !Guid.TryParseExact(journal.Receipt.Id, "N", out _))
                throw new InvalidDataException("Неверная запись журнала");
            return journal.Receipt;
        }
        catch (JsonException) { throw new InvalidDataException("Повреждён журнал"); }
    }

    private static SpeechDraft Reopen(Receipt prior)
    {
        if (prior.State == "DRAFT" && prior.Draft != null && prior.Cost.HasValue) return PartySpeech.Validate(prior.Draft);
        throw new InvalidDataException("Без повторной отправки. Состояние " + prior.State);
    }

    public SpeechDraft Recover(WorkspaceStore workspace, string source)
    {
        var draft = PartySpeech.Validate(source);
        var store = new PartySpeech(workspace);
        var name = JobName(Prepare(draft).Post, draft);
        Require(File.Exists(store.Local(name)), "Нет записи для этого исходника, ID и настроек модели");
        return Reopen(ReadReceipt(store, name));
    }

    private (Quote Quote, OpenAiPost Post) Prepare(SpeechDraft draft)
    {
        Budget.Validate();
        var tariff = OpenAiTariff.Known(Model) ?? throw new InvalidDataException("Нет проверенного тарифа");
        tariff.Validate();
        Require(Efforts(Model).Contains(Effort), "Недоступный уровень рассуждения");
        var part = draft.Text.Split('\n').Select(x => x.Split('|')).SingleOrDefault(p => p[0] == "part" && p[1] == PartId)
            ?? throw new InvalidDataException("Выберите ID конструкции");
        string task = part[2] switch
        {
            "ASK" => "Спроси, кем играет собеседник. Добавь ровно одну вставку {need} для недостающей роли.",
            "SPOTS" => "Назови число мест через {places} и спроси роль.",
            "FIT" => "Профа подходит, уточни готовность.",
            "REFUSE" => "Мягкий отказ. Укажи причину через {need}.",
            "FULL" => "Откажи, группа полная.",
            "DOUBT" => "Уточни, кем в итоге пойдёт игрок.",
            "CLARIFY" => "Спроси о роли самого игрока.",
            "UNKNOWN" => "План похода неизвестен, не утверждай фактов.",
            _ => "Нужна роль. Используй {nom} после «нужен» или {acc} после «ищем»."
        };
        var brief = $"{task} Голос {part[3]}, знакомство {part[4]}. До 70 символов. ID {PartId}.";
        var schema = new
        {
            type = "object", additionalProperties = false, required = new[] { "id", "text" },
            properties = new { id = new { type = "string", @enum = new[] { PartId } }, text = new { type = "string" } }
        };
        var post = OpenAiResponsesClient.Prepare(Model, Instructions, brief, MaxOutput, schema, Effort);
        var hash = ConfirmationHash(post.Hash, draft, tariff);
        decimal affordable = (Budget.RequestUsd * 1000000m - post.MaxInput * tariff.ExtendedCacheWriteUsd) / tariff.OutputUsd;
        return (new(hash, Instructions + "\n" + brief, tariff, post.MaxInput, tariff.Reserve(post.MaxInput, MaxOutput),
            (int)Math.Clamp(decimal.Floor(affordable), 0, 8192)), post);
    }

    public Task<SpeechDraft> RunAsync(WorkspaceStore workspace, string source, string quoteHash, bool paidConfirmed,
        OpenAiResponsesClient client, string key, CancellationToken token) =>
        RunCore(workspace, source, quoteHash, paidConfirmed, client, key, token, null);

    internal async Task<SpeechDraft> RunCore(WorkspaceStore workspace, string source, string quoteHash, bool paidConfirmed,
        OpenAiResponsesClient client, string key, CancellationToken token, string? testLedger)
    {
        token.ThrowIfCancellationRequested();
        var store = new PartySpeech(workspace);
        var draft = PartySpeech.Validate(source);
        var (quote, post) = Prepare(draft);
        Require(paidConfirmed && quoteHash == quote.Hash, "Нужно отдельное подтверждение текущей сметы");
        OpenAiResponsesClient.ValidateKey(key);
        Require(!OpenAiResponsesClient.HasSecret(Utf8.GetString(post.Body), key), "OPENAI_OUTBOUND_SECRET");
        var ledger = new OpenAiSpendLedger(workspace, testLedger);
        using var held = ledger.AcquireWorker();
        // A limit or rate change cannot turn an unresolved POST into a fresh attempt.
        string name = JobName(post, draft);
        void Save(Receipt receipt) => store.Write(name, JsonSerializer.SerializeToUtf8Bytes(
            new Journal(name, quote.Hash, quote.Reserved, receipt), PromptProfiles.CompactJson));
        if (File.Exists(store.Local(name)))
        {
            var prior = ReadReceipt(store, name);
            if (prior.State != "PREPARED")
            {
                if (prior.Cost.HasValue) ledger.Settle(Pilot, prior.Id, prior.Cost.Value);
                return Reopen(prior);
            }
            ledger.ReleaseUndispatched(Pilot, prior.Id);
        }
        Require(quote.Reserved <= Budget.RequestUsd, $"Резерв {quote.Reserved} USD выше лимита. Предел выхода {quote.AffordableOutput}, минимум 128.");
        var work = new OpenAiWork(Guid.NewGuid().ToString("N"), PartId, 1, 1, 1, post.Hash, draft.PackageHash,
            Model, OpenAiSpendLedger.Amount(quote.Reserved), DateTimeOffset.UtcNow);
        Save(new(work.Id, "PREPARED", null, null));
        Require(ledger.Reserve(Pilot, work, true, Budget), "Недостаточный доступный бюджет пилота или счёта");
        try
        {
            token.ThrowIfCancellationRequested();
            Save(new(work.Id, "ISSUED", null, null));
        }
        catch { ledger.ReleaseUndispatched(Pilot, work.Id); throw; }

        var reply = await client.GenerateAsync(post, key, token).ConfigureAwait(false);
        long? cost = reply.Usage == null ? null : OpenAiSpendLedger.Amount(quote.Price.Cost(reply.Usage));
        SpeechDraft? candidate = null;
        string status = reply.Status;
        if (status == "COMPLETE" && cost.HasValue && cost <= work.Held && !string.IsNullOrWhiteSpace(reply.ResponseId))
        {
            try
            {
                candidate = Apply(draft, reply.Text, post.Hash);
                status = "DRAFT";
            }
            catch (Exception ex) when (ex is InvalidDataException or JsonException or InvalidOperationException or KeyNotFoundException)
            { status = "INVALID_OUTPUT"; }
        }
        else if (status == "COMPLETE") status = "INDETERMINATE";
        Save(new(work.Id, status, cost, candidate?.Text));
        if (cost.HasValue) ledger.Settle(Pilot, work.Id, cost.Value);
        return candidate ?? throw new InvalidDataException($"Ответ отклонён ({status}). " +
            (cost.HasValue ? $"Учтено {OpenAiSpendLedger.Usd(cost.Value)} USD." : "Резерв сохранён."));
    }

    private SpeechDraft Apply(SpeechDraft draft, string response, string hash)
    {
        using var doc = JsonDocument.Parse(response, new JsonDocumentOptions { AllowDuplicateProperties = false, MaxDepth = 3 });
        var root = doc.RootElement;
        Require(root.EnumerateObject().Count() == 2 && root.GetProperty("id").GetString() == PartId, "Неверный ID");
        string text = root.GetProperty("text").GetString() ?? "";
        Require(!text.Contains('|') && !text.Any(char.IsControl) && text.ReplaceLineEndings("") == text, "Не одна конструкция");
        var lines = draft.Text.Split('\n');
        int index = Array.FindIndex(lines, l => l.StartsWith($"part|{PartId}|", StringComparison.Ordinal));
        var fields = lines[index].Split('|');
        fields[5] = text;
        fields[6] = (Model == Sol ? "sol-" : "astra-") + hash;
        lines[index] = string.Join('|', fields);
        return PartySpeech.Validate(string.Join('\n', lines));
    }
}
