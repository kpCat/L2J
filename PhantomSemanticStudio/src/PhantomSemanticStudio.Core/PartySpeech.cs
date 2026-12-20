using System.Text.RegularExpressions;
using static PhantomSemanticStudio.Core.V4Rules;

namespace PhantomSemanticStudio.Core;

public sealed record SpeechDraft(string Text, string SourceHash, string DictionaryHash, string PackageHash, int Count);

/// <summary>One reviewed unit is a small, complete source. Only NEED is referenced, and it can only reference a case.</summary>
public sealed class PartySpeech(WorkspaceStore workspace)
{
    private const string Schema = "PWS/1";
    private static readonly string[] Acts = ["ASK", "SPOTS", "FIT", "REFUSE", "FULL", "DOUBT", "CLARIFY", "UNKNOWN", "NEED"];
    private const int Cap = 65536;

    public static string Read(string path) => Utf8.GetString(ReadBytes(PathSafety.Canonical(path), Cap));
    public static SpeechDraft Validate(string source)
    {
        Require(source.Length <= Cap, "Превышен размер исходника");
        var text = source.Replace("\r\n", "\n");
        if (!text.EndsWith('\n')) text += "\n";
        var bytes = Utf8.GetBytes(text);
        var lines = text[..^1].Split('\n');
        Require(bytes.Length <= Cap - 160 && lines.Length <= 513 && lines[0] == Schema, "Нужна схема PWS/1, до 512 записей и 65376 байт");
        var ids = new HashSet<string>();
        var aliases = new HashSet<string>();
        var forms = new HashSet<string>();
        var buckets = new Dictionary<string, int>();
        var roles = new List<string>();
        for (int i = 1; i < lines.Length; i++)
        {
            string error = $"Строка {i + 1}. ";
            var p = lines[i].Split('|');
            Require(p.Length >= 2 && Tag(p[1]) && ids.Add(p[1]), error + "Неверный или повторный ID");
            if (p[0] == "role")
            {
                Require(p.Length == 5 && p[1] is "heal" or "damage" or "tank", error + "Неизвестная роль");
                var words = p[4].Split(',');
                Require(words.Length <= 32 && words.All(w => aliases.Add(w)) &&
                    words.Concat([p[2], p[3]]).All(w => Regex.IsMatch(w, @"\A[а-я]{1,20}\z")), error + "Ошибка словоформы или дубль алиаса");
                roles.Add(lines[i]);
                continue;
            }
            Require(p.Length == 7 && p[0] == "part" && Acts.Contains(p[2]) &&
                p[3] is "any" or "calm" or "open" or "empathetic" or "direct" && p[4] is "any" or "friend" &&
                (p[6] == "editor" || Regex.IsMatch(p[6], @"\A(sol|astra)-[0-9a-f]{64}\z")), error + "Проверьте вид, голос, знакомство и источник");
            string slot = p[2] switch
            {
                "ASK" or "REFUSE" => "{need}",
                "SPOTS" => "{places}",
                "NEED" => p[5].Contains("{nom}") ? "{nom}" : "{acc}",
                _ => ""
            };
            var literal = p[5];
            if (p[2] == "NEED")
                Require(!literal.Contains("нужен {acc}") && !literal.Contains("ищем {nom}") && !literal.Contains("без {nom}"),
                    error + "Неверное управление роли");
            if (slot != "")
            {
                int at = literal.IndexOf(slot, StringComparison.Ordinal);
                Require(at >= 0 && (at == 0 || literal[at - 1] == ' ') &&
                    (at + slot.Length == literal.Length || " ,.?!".Contains(literal[at + slot.Length])), error + "Нужен аргумент " + slot);
                literal = literal.Remove(at, slot.Length);
            }
            Require(p[5].Length is > 0 and <= 80 && p[5].Trim() == p[5] && !p[5].Contains("  ") &&
                Regex.IsMatch(literal, @"\A[А-Яа-яЁё ,.!?…—-]+\z") && Regex.IsMatch(literal, "[А-Яа-яЁё]") &&
                !Regex.IsMatch(literal.ToLowerInvariant(), @"[а-яё]\.[а-яё]|инвайт|пригласил|кину[л]? пати|заброни|резерв|взял тебя"),
                error + "Недопустимая вставка, команда, ссылка или обещание");
            Require(forms.Add(p[5].ToLowerInvariant()), error + "Повтор текста");
            var key = string.Join('|', p[2], p[3], p[4]);
            Require((buckets[key] = buckets.GetValueOrDefault(key) + 1) <= 8, error + "Больше восьми вариантов");
        }
        Require(roles.Count == 3 && Acts.All(a => buckets.ContainsKey(a + "|any|any")), "Нет обязательной роли или общей конструкции");
        var dictionary = Hash(Utf8.GetBytes(string.Join('\n', roles) + "\n"));
        var hash = Hash(bytes);
        return new(text, hash, dictionary, Hash(Payload(text, hash, dictionary)), lines.Length - 1);
    }

    private static byte[] Payload(string text, string hash, string dictionary) =>
        Utf8.GetBytes($"{Schema}|{hash}|{dictionary}\n{text}");

    internal string Local(string name)
    {
        workspace.Check();
        _ = new V4Workspace(workspace.Root, workspace.ProtectedRoot);
        return PathSafety.ResolveRelative(workspace.Root, "speech/" + name);
    }

    internal void Write(string name, byte[] bytes, bool replace = true)
    {
        var destination = Local(name);
        Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
        var tmp = Local(Guid.NewGuid().ToString("N") + ".tmp");
        try
        {
            using (var output = new FileStream(tmp, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            { output.Write(bytes); output.Flush(true); }
            File.Move(tmp, Local(name), replace);
        }
        finally { if (File.Exists(tmp)) File.Delete(tmp); }
    }

    public SpeechDraft Import(string source)
    {
        var draft = Validate(source);
        var path = Local("draft.txt");
        if (!File.Exists(path) || Read(path) != draft.Text)
        {
            if (File.Exists(Local("review.txt"))) Write("review.txt", []);
            Write("draft.txt", Utf8.GetBytes(draft.Text));
        }
        return draft;
    }

    public SpeechDraft Current() => Validate(Read(Local("draft.txt")));

    private SpeechDraft Exact(string source)
    {
        var current = Current();
        Require(current == Validate(source), "Черновик изменился. Сохраните и проверьте заново");
        return current;
    }

    public void Approve(string source, string expectedHash, bool reviewed)
    {
        var draft = Exact(source);
        Require(reviewed && expectedHash == draft.PackageHash, "Требуется решение редактора для текущих байтов");
        Write("review.txt", Utf8.GetBytes(draft.PackageHash));
    }

    public string Export(string source)
    {
        var draft = Exact(source);
        Require(File.Exists(Local("review.txt")) && Read(Local("review.txt")) == draft.PackageHash, "Нет актуального одобрения");
        string name = "proposal-" + draft.PackageHash + ".pws";
        byte[] data = Payload(draft.Text, draft.SourceHash, draft.DictionaryHash);
        if (!File.Exists(Local(name))) Write(name, data, false);
        Require(ReadBytes(Local(name), Cap).AsSpan().SequenceEqual(data), "Предложение повреждено");
        return Local(name);
    }

    public static string Comparison(string source, string path)
    {
        var result = Read(path);
        Require(result.StartsWith("PWS/1|" + Validate(source).PackageHash + "\n", StringComparison.Ordinal), "Другой пакет Java");
        return result;
    }
}
