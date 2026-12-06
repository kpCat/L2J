import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;

/** Verifies directory overrides before Ant creates or removes build output. */
class AntBuildPaths
{
	public static void main(String[] args) throws IOException
	{
		final Path runtime = canonical(Path.of(args[0]), false);
		final Path datapack = canonical(Path.of(args[1]), false);
		final Path dependencies = canonical(Path.of(args[2]), false);
		final Path[] inputs = { runtime, datapack, dependencies };
		final Path build = canonical(Path.of(args[3]), true);
		if (Arrays.stream(inputs).anyMatch(input -> build.startsWith(input) || input.startsWith(build)))
		{
			throw new IOException("Build directory overlaps a datapack or dependency input: " + build);
		}

		for (int i = 4; i < args.length; i++)
		{
			final Path output = canonical(Path.of(args[i]), true);
			if (output.equals(build) || !output.startsWith(build))
			{
				throw new IOException("Build output must be inside the build directory: " + output);
			}
			if (Files.isRegularFile(output))
			{
				for (Path libs : new Path[] { runtime.resolve("libs"), datapack.resolve("libs"), dependencies })
				{
					for (String name : new String[] { "GameServer.jar", "LoginServer.jar" })
					{
						final Path input = libs.resolve(name);
						if (Files.isRegularFile(input) && Files.isSameFile(output, input))
						{
							throw new IOException("Build output aliases a protected server JAR: " + output);
						}
					}
				}
			}
		}
	}

	private static Path canonical(Path path, boolean output) throws IOException
	{
		final Path absolute = path.toAbsolutePath().normalize();
		Path result = null;
		for (Path parent = absolute; parent != null; parent = parent.getParent())
		{
			try
			{
				final BasicFileAttributes attributes = Files.readAttributes(parent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
				final Path real = parent.toRealPath();
				if (output && (attributes.isSymbolicLink() || attributes.isOther() || !parent.equals(real)))
				{
					throw new IOException("Build output traverses a filesystem alias: " + parent);
				}
				if (result == null)
				{
					result = real.resolve(parent.relativize(absolute));
					if (!output)
					{
						return result;
					}
				}
			}
			catch (NoSuchFileException absent)
			{
				if (Files.isSymbolicLink(parent))
				{
					throw new IOException("Dangling filesystem alias: " + parent, absent);
				}
			}
		}
		if (result == null)
		{
			throw new IOException("Cannot resolve filesystem path: " + path);
		}
		return result;
	}
}
