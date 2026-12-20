using System.Net;
using System.Text.Json;
using PhantomSemanticStudio.Core;

internal static partial class Program
{
    private static async Task<int> ProceduralSpeech074(string root, string sample)
    {
        var source = Path.GetFullPath(sample);
        var dir = PathSafety.Canonical(root);
        PathSafety.AssertDisjoint(Path.GetDirectoryName(source)!, dir);
        Assert(!Directory.Exists(dir), "Нужен новый изолированный каталог");
        using var workspace = new WorkspaceStore(PathSafety.ResolveRelative(dir, "workspace"), Path.GetDirectoryName(source)!);
        var store = new PartySpeech(workspace);
        var d = store.Import(PartySpeech.Read(source));
        Assert(d == store.Import(d.Text), "Повторный импорт");

        static void Block(Action attempt)
        {
            try { attempt(); }
            catch (InvalidDataException) { return; }
            throw new Exception("Принят неверный ввод");
        }

        foreach (var bad in new[] { d.Text.Replace("role|heal", "role|hell"), d.Text.Replace("Ты кем? {need}", "Ты кем?"),
            d.Text.Replace("ask.more", "ask.base"), d.Text.Replace("Кем?", "/invite"), d.Text.Replace("{need}", "{broken}"),
            d.Text.Replace("{nom}", "{need}"), d.Text.Replace("Кем?", "Кем? https://x"), d.Text.Replace("хил,хилом", "хил,хил"),
            d.Text.Replace("нужен {nom}", "нужен {acc}"), d.Text.Replace("дд,дамагер", "дд,/биш") })
        {
            Block(() => store.Import(bad));
            Assert(store.Current() == d, "Частичная запись");
        }
        Block(() => store.Local("../escape"));
        Block(() => store.Export(d.Text));
        Block(() => store.Approve(d.Text, d.PackageHash, false));
        store.Approve(d.Text, d.PackageHash, true); // Test fixture only. No operator authority.
        string first = store.Export(d.Text);
        var bytes = File.ReadAllBytes(first);
        var comparison = PathSafety.ResolveRelative(dir, "preview.txt");
        File.WriteAllText(comparison, "PWS/1|" + d.PackageHash + "\nПример проверки\n");
        Assert(PartySpeech.Comparison(d.Text, comparison).Contains("Пример"), "Нет сравнения");
        Assert(V4Rules.Hash(bytes) == d.PackageHash && File.ReadAllBytes(store.Export(d.Text)).SequenceEqual(bytes), "Повторный экспорт");
        Console.WriteLine($"TEST_REVIEW A {d.PackageHash} {first}");
        var changed = store.Import(d.Text.Replace("нужен {nom}", "очень нужен {nom}"));
        Block(() => PartySpeech.Comparison(changed.Text, comparison));
        Block(() => store.Export(changed.Text));
        Block(() => store.Approve(changed.Text, d.PackageHash, true));
        store.Approve(changed.Text, changed.PackageHash, true);
        Console.WriteLine($"TEST_REVIEW B {changed.PackageHash} {store.Export(changed.Text)}");
        var win = Path.Combine(AppContext.BaseDirectory, "../../../../../src/PhantomSemanticStudio.WinForms");
        Assert(File.ReadAllText(Path.Combine(win, "MainForm.Designer.cs")).Contains("btnSpeech.Click += Speech_Click") &&
            File.ReadAllText(Path.Combine(win, "MainForm.cs")).Contains("new PartySpeechForm()"), "Нет входа");
        var code = File.ReadAllText(Path.Combine(win, "PartySpeechForm.cs"));
        var layout = File.ReadAllText(Path.Combine(win, "PartySpeechForm.Designer.cs"));
        foreach (var handler in new[] { "Save", "Approve", "Export", "Compare", "Send", "Cancel", "Recover" })
            Assert(layout.Contains(handler.ToLowerInvariant() + ".Click += " + handler + "_Click;"), handler);
        foreach (var call in new[] { "speech.Approve(", "speech.Export(", "request.RunAsync(", "speech.Import(", "PartySpeech.Comparison(", "Request().Recover(" })
            Assert(code.Contains(call), call);

        var budget = new OpenAiBudget(GrantUsd: 3m, RequestUsd: .5m);
        var request = new SpeechRequest(SpeechRequest.Sol, "medium", "ask.base", 2048, budget);
        var sol = request.Estimate(d.Text);
        var astra = (request with { Model = SpeechRequest.Astra, Effort = "high" }).Estimate(d.Text);
        Assert(sol.Price.Cost(new(4000, 0, 2000)) == .028m && astra.Price.Cost(new(4000, 0, 2000)) == .112m, "Standard");
        Assert(sol.Price.Cost(new(4000, 1000, 2000, 2000, 1000)) == .0296m, "Кеш");
        Assert(request.ConfirmationHash("same", d, sol.Price) != request.ConfirmationHash("same", d, sol.Price with { OutputUsd = 11m }),
            "Старое согласие пережило смену цены");
        Assert(sol.Hash != astra.Hash && sol.Hash != (request with { Effort = "high" }).Estimate(d.Text).Hash &&
            sol.Hash != request.Estimate(changed.Text).Hash, "Смета не изменена");
        Block(() => (request with { Effort = "none" }).Estimate(d.Text));
        Block(() => (request with { Model = SpeechRequest.Astra, Effort = "medium" }).Estimate(d.Text));
        Block(() => (request with { Model = "unknown" }).Estimate(d.Text));
        Console.WriteLine($"Standard Sol {sol.MaxInput} {sol.Reserved} Astra {astra.MaxInput} {astra.Reserved}");
        int count = 0;
        string mode = "ok";
        using var wire = new HttpClient(new CampaignHttp(async (message, token) =>
        {
            count++;
            Assert(message.Method == HttpMethod.Post && message.RequestUri!.AbsolutePath == "/v1/responses", "POST");
            using var json = JsonDocument.Parse(await message.Content!.ReadAsByteArrayAsync(token));
            var body = json.RootElement;
            string model = body.GetProperty("model").GetString()!;
            string effort = body.GetProperty("reasoning").GetProperty("effort").GetString()!;
            var format = body.GetProperty("text").GetProperty("format");
            var id = format.GetProperty("schema").GetProperty("properties").GetProperty("id").GetProperty("enum")[0].GetString();
            Assert((model == SpeechRequest.Astra ? effort == "high" : effort == "medium") && !body.TryGetProperty("tools", out _) &&
                !body.GetProperty("store").GetBoolean() && format.GetProperty("strict").GetBoolean() &&
                !format.GetProperty("schema").GetProperty("additionalProperties").GetBoolean(), "Неверный запрос");
            if (mode == "lost") throw new HttpRequestException();
            if (mode == "rate") return CampaignReply(HttpStatusCode.TooManyRequests, "{}");
            var text = JsonSerializer.Serialize(new { id = mode == "wrong" ? "other" : id, text = "На ком играешь? {need}" });
            return CampaignReply(HttpStatusCode.OK, JsonSerializer.Serialize(new
            {
                id = "resp_offline", status = "completed", model = mode == "drift" ? "bad" : model, service_tier = "default",
                output = new object[] { new { type = "reasoning" }, new { type = "message", role = "assistant",
                    content = new[] { new { type = mode == "refusal" ? "refusal" : "output_text", text = mode == "broken" ? "{" : text } } } },
                usage = mode == "missing" ? null : new { input_tokens = 4000, output_tokens = 2000, output_tokens_details = new { reasoning_tokens = 1000 } }
            }));
        }));
        using var client = new OpenAiResponsesClient(wire);
        var ledger = PathSafety.ResolveRelative(dir, "ledger");
        async Task Run(SpeechRequest job, bool succeeds, bool confirmed = true, string? hash = null)
        {
            try
            {
                var reply = await job.RunCore(workspace, d.Text, hash ?? job.Estimate(d.Text).Hash, confirmed, client, FakeCredential,
                    CancellationToken.None, ledger);
                Assert(succeeds && reply.Text.Contains("На ком играешь?") && store.Current() == changed, "Черновик");
            }
            catch (InvalidDataException) when (!succeeds) { return; }
            Assert(succeeds, "Ожидался отказ");
        }
        await Run(request, false, false);
        try
        {
            await request.RunCore(workspace, d.Text, sol.Hash, true, client, FakeCredential, new CancellationToken(true), ledger);
            throw new Exception("Отмена не сработала");
        }
        catch (OperationCanceledException) { }
        await Run(request with { Budget = budget with { GrantUsd = 0 } }, false);
        var high = request with { Model = SpeechRequest.Astra, Effort = "high" };
        await Run(high, false, hash: sol.Hash);
        await Run(high with { Budget = budget with { RequestUsd = .10m } }, false);
        Assert(count == 0, "Лишний POST");
        await Run(request, true);
        await Run(high, true);
        Assert(high.Recover(workspace, d.Text).Text.Contains("На ком играешь?"), "Офлайн-восстановление");
        Block(() => high.Recover(workspace, changed.Text));
        var otherPrice = high with { Budget = budget with { RequestUsd = .40m } };
        await Run(otherPrice, false, hash: astra.Hash);
        await Run(high, true);
        var spent = new OpenAiSpendLedger(workspace, ledger);
        Assert(count == 2 && spent.Spent("party-speech-v1", DateTimeOffset.UtcNow).Campaign == .14m, "Двойная оплата");
        foreach (var fault in new[] { "refusal", "wrong", "rate", "drift", "broken", "missing", "lost" })
        {
            mode = fault;
            var next = request with { MaxOutput = 2050 + count };
            int before = count;
            await Run(next, false);
            await Run(next, false);
            Assert(count == before + 1, "Повтор " + fault);
            Block(() => next.Recover(workspace, d.Text));
        }
        Assert(spent.Spent("party-speech-v1", DateTimeOffset.UtcNow).Campaign > .14m + 3 * .028m, "Потерян резерв");
        Console.WriteLine($"PASS K1 K2 · {count} simulated POST, external 0");
        return 0;
    }
}
