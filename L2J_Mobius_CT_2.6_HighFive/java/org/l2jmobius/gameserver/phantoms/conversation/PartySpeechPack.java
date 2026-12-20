/*
 * Copyright (c) 2013 L2jMobius
 */
package org.l2jmobius.gameserver.phantoms.conversation;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

/** Startup-only PWS/1. A sentence may reference one NEED clause, which may reference one grammatical case. */
public final class PartySpeechPack
{
	public enum Act { ASK, SPOTS, FIT, REFUSE, FULL, DOUBT, CLARIFY, UNKNOWN, NEED }
	public enum Role { HEAL, DAMAGE, TANK }
	private record Forms(String nominative, String accusative) { }
	private record Part(String id, String text) { }
	private record Bucket(Act act, String voice, String relation) { }
	public record Line(String text, String form, String clause, int examined) { }

	private final String _hash;
	private final Map<String, Role> _aliases = new HashMap<>();
	private final Map<Role, Forms> _forms = new HashMap<>();
	private final Map<Bucket, List<Part>> _index = new HashMap<>();

	public String hash() { return _hash; }
	Role role(String word) { return _aliases.get(word); }

	public static Optional<PartySpeechPack> open(boolean enabled, Path path)
	{
		if (!enabled) { return Optional.empty(); }
		try { return Optional.of(load(path)); }
		catch (IOException | RuntimeException invalid)
		{
			Logger.getLogger(PartySpeechPack.class.getName()).warning("Party speech rejected, retaining the previous conversation route.");
			return Optional.empty();
		}
	}

	public static PartySpeechPack load(Path path) throws IOException
	{
		final Path file = path.toAbsolutePath().normalize();
		for (Path p = file; p != null; p = p.getParent())
		{
			require(!Files.isSymbolicLink(p) && !Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther());
		}
		require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS));
		try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS))
		{
			final byte[] data = stream.readNBytes(65537);
			require(data.length <= 65536);
			final String wire = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
			return new PartySpeechPack(wire);
		}
	}

	private PartySpeechPack(String wire)
	{
		_hash = digest(wire);
		final int start = wire.indexOf('\n') + 1;
		require((start == 136) && wire.endsWith("\n") && !wire.contains("\r"));
		final String[] header = wire.substring(0, start - 1).split("\\|", -1);
		final String source = wire.substring(start);
		require((header.length == 3) && header[0].equals("PWS/1") && digest(source).equals(header[1]) && (source.getBytes(StandardCharsets.UTF_8).length <= 65376));
		final String[] lines = source.substring(0, source.length() - 1).split("\n", -1);
		require((lines.length <= 513) && lines[0].equals("PWS/1"));
		final Set<String> ids = new HashSet<>();
		final Set<String> literals = new HashSet<>();
		final StringBuilder dictionary = new StringBuilder();
		for (int i = 1; i < lines.length; i++)
		{
			final String[] p = lines[i].split("\\|", -1);
			require((p.length >= 2) && p[1].matches("[a-z][a-z0-9_.-]{0,63}") && ids.add(p[1]));
			if ("role".equals(p[0]))
			{
				require((p.length == 5) && p[2].matches("[а-я]{1,20}") && p[3].matches("[а-я]{1,20}"));
				final Role role = Role.valueOf(p[1].toUpperCase(Locale.ROOT));
				_forms.put(role, new Forms(p[2], p[3]));
				final String[] words = p[4].split(",", -1);
				require(words.length <= 32);
				for (String word : words) { require(word.matches("[а-я]{1,20}") && (_aliases.put(word, role) == null)); }
				dictionary.append(lines[i]).append('\n');
				continue;
			}
			require((p.length == 7) && "part".equals(p[0]) && p[3].matches("any|calm|open|empathetic|direct") && p[4].matches("any|friend")
				&& p[6].matches("editor|(?:sol|astra)-[0-9a-f]{64}") && literals.add(p[5].toLowerCase(Locale.ROOT)));
			final Act act = Act.valueOf(p[2]);
			validate(act, p[5]);
			final var parts = _index.computeIfAbsent(new Bucket(act, p[3], p[4]), ignored -> new ArrayList<>());
			require(parts.size() < 8);
			parts.add(new Part(p[1], p[5]));
		}
		require((_forms.size() == 3) && digest(dictionary.toString()).equals(header[2]));
		for (Act act : Act.values()) { require(_index.containsKey(new Bucket(act, "any", "any"))); }
	}

	private static void validate(Act act, String text)
	{
		if (act == Act.NEED) { require(!text.contains("нужен {acc}") && !text.contains("ищем {nom}") && !text.contains("без {nom}")); }
		final String slot = switch (act)
		{
			case ASK, REFUSE -> "{need}";
			case SPOTS -> "{places}";
			case NEED -> text.contains("{nom}") ? "{nom}" : "{acc}";
			default -> "";
		};
		final int at = text.indexOf(slot);
		final int end = at + slot.length();
		require((text.length() <= 80) && text.equals(text.strip()) && !text.contains("  ") && (at >= 0)
			&& (slot.isEmpty() || (((at == 0) || (text.charAt(at - 1) == ' ')) && ((end == text.length()) || (" ,.?!".indexOf(text.charAt(end)) >= 0)))));
		final String plain = (text.substring(0, at) + text.substring(end)).toLowerCase(Locale.ROOT);
		require(plain.matches("[а-яё ,.!?…—-]+") && plain.matches(".*[а-яё].*") && !plain.matches(".*(?:[а-яё]\\.[а-яё]|инвайт|пригласил|кину[л]? пати|заброни|резерв|взял тебя).*"));
	}

	private static String digest(String value)
	{
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
		catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
	}

	private static void require(boolean ok)
	{
		if (!ok) { throw new IllegalArgumentException("Invalid PWS/1 package"); }
	}

	public static String places(int n)
	{
		return switch (n)
		{
			case 1 -> "одно место";
			case 2 -> "два места";
			case 3 -> "три места";
			case 4 -> "четыре места";
			case 5 -> "пять мест";
			case 6 -> "шесть мест";
			case 7 -> "семь мест";
			case 8 -> "восемь мест";
			default -> throw new IllegalArgumentException("No such party capacity");
		};
	}

	private List<Part> options(Act act, String voice, boolean friend)
	{
		final List<Part> result = new ArrayList<>();
		if (friend)
		{
			result.addAll(_index.getOrDefault(new Bucket(act, voice, "friend"), List.of()));
			result.addAll(_index.getOrDefault(new Bucket(act, "any", "friend"), List.of()));
		}
		result.addAll(_index.getOrDefault(new Bucket(act, voice, "any"), List.of()));
		result.addAll(_index.get(new Bucket(act, "any", "any")));
		return result;
	}

	public Optional<Line> render(Act act, Role role, int free, String voice, boolean friend, int event, String previous, String previousClause)
	{
		final var choices = options(act, voice, friend);
		final boolean needsRole = (act == Act.ASK) || (act == Act.REFUSE);
		if ((act == Act.NEED) || (needsRole && (role == null))) { return Optional.empty(); }
		final var clauses = needsRole ? options(Act.NEED, voice, friend) : List.of(new Part("", ""));
		final int special = choices.size() - _index.get(new Bucket(act, "any", "any")).size();
		final int offset = Math.floorMod(event, (special == 0) || (Math.floorMod(event, 4) == 0) ? choices.size() : special);
		final int clauseOffset = Math.floorMod(Integer.rotateLeft(event, 13), clauses.size());
		int attempts = 0;
		for (int i = 0; i < choices.size(); i++)
		{
			final var main = choices.get((offset + i) % choices.size());
			if ((choices.size() > 1) && main.id().equals(previous)) { continue; }
			for (int k = 0; k < clauses.size(); k++)
			{
				final var clause = clauses.get((clauseOffset + k) % clauses.size());
				if ((clauses.size() > 1) && clause.id().equals(previousClause)) { continue; }
				if (++attempts > 16) { return Optional.empty(); }
				String text = main.text();
				if (needsRole)
				{
					final Forms forms = _forms.get(role);
					String need = clause.text().replace("{nom}", forms.nominative()).replace("{acc}", forms.accusative());
					if (text.matches(".*[?!.] \\{need\\}.*")) { need = Character.toUpperCase(need.charAt(0)) + need.substring(1); }
					text = text.replace("{need}", need);
				}
				if (act == Act.SPOTS) { text = text.replace("{places}", places(free)); }
				if ((text.codePointCount(0, text.length()) <= 100) && (text.getBytes(StandardCharsets.UTF_8).length <= 240))
				{
					return Optional.of(new Line(text, main.id(), clause.id(), attempts));
				}
			}
		}
		return Optional.empty();
	}
}
