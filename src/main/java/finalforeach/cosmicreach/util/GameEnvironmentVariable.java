package finalforeach.cosmicreach.util;

import java.util.Optional;

public class GameEnvironmentVariable
{
	public final String key;

	private GameEnvironmentVariable(String key)
	{
		this.key = key;
	}

	public static GameEnvironmentVariable create(String key)
	{
		return new GameEnvironmentVariable(key);
	}

	public String get()
	{
		return System.getenv(key);
	}

	public Optional<Boolean> asBoolean()
	{
		String val = get();
		if (val == null)
		{
			return Optional.empty();
		}
		val = val.toLowerCase();

		return Optional.of("1".equals(val) || "true".equals(val));
	}
}
