using System.Globalization;
using PhantomSemanticStudio.Core;

namespace PhantomSemanticStudio.WinForms;

public partial class PartySpeechForm : Form
{
    private WorkspaceStore workspace = null!;
    private PartySpeech speech = null!;
    private CancellationTokenSource? operation;

    public PartySpeechForm()
    {
        InitializeComponent();
    }

    internal void SetWorkspace(WorkspaceStore store)
    {
        workspace = store;
        speech = new PartySpeech(store);
        model.Items.AddRange([SpeechRequest.Sol, SpeechRequest.Astra]);
        model.SelectedIndex = 0;
    }

    private void Model_Changed(object? sender, EventArgs e)
    {
        reason.Items.Clear();
        reason.Items.AddRange(SpeechRequest.Efforts(model.Text));
        reason.SelectedIndex = 0;
    }

    private void Display(Func<string> action)
    {
        try { if (operation == null) result.Text = action(); }
        catch (Exception ex) when (ex is IOException or InvalidDataException or ArgumentException or FormatException or OverflowException or UnauthorizedAccessException)
        { result.Text = ex.Message; }
    }

    private string ShowDraft(string text)
    {
        editor.Text = text.Replace("\r\n", "\n").Replace("\n", Environment.NewLine);
        var draft = PartySpeech.Validate(text);
        return $"Записей {draft.Count}. SHA-256 предложения {draft.PackageHash}.";
    }

    private void Open_Click(object? sender, EventArgs e) => Display(() =>
    {
        using var dialog = new OpenFileDialog();
        return dialog.ShowDialog(this) == DialogResult.OK ? ShowDraft(PartySpeech.Read(dialog.FileName)) : result.Text;
    });

    private void Restore_Click(object? sender, EventArgs e) => Display(() => ShowDraft(speech.Current().Text));
    private void Save_Click(object? sender, EventArgs e) => Display(() => ShowDraft(speech.Import(editor.Text).Text) + " Сохранено.");
    private void Export_Click(object? sender, EventArgs e) => Display(() => "Предложение без установки, Java не проверяла. " + speech.Export(editor.Text));
    private void Compare_Click(object? sender, EventArgs e) => Display(() =>
    {
        using var dialog = new OpenFileDialog();
        return dialog.ShowDialog(this) == DialogResult.OK ? PartySpeech.Comparison(editor.Text, dialog.FileName).ReplaceLineEndings() : result.Text;
    });

    private void Approve_Click(object? sender, EventArgs e) => Display(() =>
    {
        var draft = PartySpeech.Validate(editor.Text);
        if (!Confirm($"Проверены все записи ({draft.Count}), словарь, грамматика и стиль? Одобрить для экспорта?\n{draft.PackageHash}"))
            return "Без изменений.";
        speech.Approve(editor.Text, draft.PackageHash, true);
        return "Редактор одобрил эту версию. Экспорт выполняется отдельно.";
    });

    private bool Confirm(string text) => MessageBox.Show(this, text, Text, MessageBoxButtons.YesNo, MessageBoxIcon.Question,
        MessageBoxDefaultButton.Button2) == DialogResult.Yes;

    private static decimal Dollars(string value) => decimal.Parse(value.Replace(',', '.'), NumberStyles.AllowDecimalPoint, CultureInfo.InvariantCulture);

    private SpeechRequest Request() => new(model.Text, reason.Text, part.Text.Trim(), int.Parse(tokens.Text, CultureInfo.InvariantCulture),
        new OpenAiBudget(GrantUsd: Dollars(grant.Text), RequestUsd: Dollars(limit.Text)));

    private static string Describe(SpeechRequest.Quote q) =>
        $"{q.Brief}\r\n{q.Price.Model} · Standard {q.Price.Checked:yyyy-MM-dd} · USD за миллион (вход / кеш / запись 30 мин / 12 ч / выход) " +
        $"{q.Price.InputUsd} / {q.Price.CachedUsd} / {q.Price.CacheWriteUsd} / {q.Price.ExtendedCacheWriteUsd} / {q.Price.OutputUsd}.\r\n" +
        $"Вход до {q.MaxInput}, резерв {q.Reserved} USD. При таком лимите выход до {q.AffordableOutput} (минимум 128). " +
        $"Запас 1 USD, пилот и сутки до 2 USD. {q.Price.Source}\r\n{q.Hash}";

    private void Estimate_Click(object? sender, EventArgs e) => Display(() => Describe(Request().Estimate(editor.Text)));

    private async void Send_Click(object? sender, EventArgs e)
    {
        if (operation != null) return;
        try
        {
            var request = Request();
            string source = editor.Text;
            var quote = request.Estimate(source);
            result.Text = Describe(quote);
            if (quote.Reserved > request.Budget.Available(true, 0, 0, 0, 0))
            { result.AppendText("\r\nНедостаточен лимит запроса или выделенная сумма с учётом запаса."); return; }
            if (!Confirm(result.Text + $"\nРазрешить один платный запрос ({request.Effort}, выход до {request.MaxOutput}) сохранённым ключом?")) return;
            operation = new CancellationTokenSource();
            editor.ReadOnly = cancel.Enabled = true;
            send.Enabled = false;
            using var client = new OpenAiResponsesClient();
            var token = operation.Token;
            var draft = await Task.Run(() => request.RunAsync(workspace, source, quote.Hash, true, client,
                new OpenAiKeyVault(workspace).Read(), token), token);
            result.Text = ShowDraft(draft.Text) + " Предложение модели в редакторе. Проверьте и сохраните вручную.";
        }
        catch (OperationCanceledException) { result.Text = "Запуск отменён."; }
        catch (InvalidDataException ex) { result.Text = ex.Message; }
        catch (Exception) { result.Text = "Проверьте хранилище ключа и журнал speech. Автоповтора нет."; }
        finally
        {
            operation?.Dispose();
            operation = null;
            editor.ReadOnly = cancel.Enabled = false;
            send.Enabled = true;
        }
    }

    private void Recover_Click(object? sender, EventArgs e) => Display(() =>
        ShowDraft(Request().Recover(workspace, editor.Text).Text) + " Открыт ответ из журнала без отправки. Проверьте изменения.");

    private void Cancel_Click(object? sender, EventArgs e) => operation?.Cancel();
    private void Speech_Closing(object? sender, FormClosingEventArgs e)
    {
        if (operation != null) { e.Cancel = true; operation.Cancel(); }
    }
}
