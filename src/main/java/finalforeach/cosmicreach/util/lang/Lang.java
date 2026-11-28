package finalforeach.cosmicreach.util.lang;

import java.text.DecimalFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.ObjectSet;

import finalforeach.cosmicreach.util.assets.GameAssetLoader;
import finalforeach.cosmicreach.util.assets.GameAssetLoaderUtils;
import finalforeach.cosmicreach.util.logging.Logger;
import finalforeach.cosmicreach.util.settings.Preferences;

public class Lang implements Json.Serializable
{
	public static Lang gameDefaultLang;
	public static Lang currentLang;
	private static String defaultLangTag = "en_us";
	private static Array<Lang> languages = new Array<>();
	private String langTag;
	private String name;
	private Map<String, String> mappedStrings = new HashMap<>();
	private final Map<String, String> remoteBackupStrings = new HashMap<>();
	private final Set<String> remoteAddedKeys = new HashSet<>();
	private Array<Lang> fallBackLanguages;
	private String[] fallbackTags;
	private DecimalFormat percentFormatter;

	@Override
	public String toString()
	{
		return getLangTag();
	}

	public String getLangTag()
	{
		return langTag;
	}

	static ObjectSet<String> loadedLangFolders = new ObjectSet<String>();

	public static void loadLanguages(boolean loadAll)
	{
		Json json = new Json();
		String chosenLangTag = Preferences.chosenLang.getValue();
		if (chosenLangTag == null)
		{
			chosenLangTag = getSystemLangTag();
		}

		Logger.info("Loading language files...");
		if (loadAll)
		{
			ObjectSet<String> langFolders = new ObjectSet<String>();
			String start = "base:lang/";
			String end = "/game.json";
			GameAssetLoader.forEachAsset("lang", ".json", (p, _) -> {
				if (!p.startsWith(start) || !p.endsWith(end))
				{
					return;
				}
				if (!loadedLangFolders.contains(p))
				{
					langFolders.add(p);
				}
			});

			for (String langPath : langFolders)
			{
				String langTag = langPath.replace(start, "").replace(end, "");
				loadLangByTag(json, langTag);
			}
		} else
		{
			loadLangByTag(json, defaultLangTag);
			if (chosenLangTag != null)
			{
				loadLangByTag(json, chosenLangTag);
			}
		}

		if (chosenLangTag != null)
		{
			Lang lang = getLangByTag(chosenLangTag);
			if (lang != null)
			{
				currentLang = lang;
			}
		}

		if (currentLang == null)
		{
			currentLang = gameDefaultLang;
		}

		Logger.info("Calculating language fallbacks...");
		for (var l : languages)
		{
			l.calculateFallbacks(new ObjectSet<>());
		}

		languages.sort((a, b) -> a.langTag.compareTo(b.langTag));
	}

	public static String getSystemLangTag()
	{
		String sysTag = Locale.getDefault().toString().toLowerCase();
		Logger.info("Choosing system locale: " + sysTag);
		FileHandle handle = GameAssetLoader.loadAsset("base:lang/" + sysTag + "/game.json", false);
		return (handle != null && handle.exists()) ? sysTag : null;
	}

	private static Lang loadLangByTag(Json json, String langTag)
	{
		if (langTag == null || langTag.isEmpty())
		{
			return null;
		}

		Lang existing = getLangByTag(langTag);
		if (existing != null)
		{
			return existing;
		}

		String langPath = "base:lang/" + langTag + "/game.json";
		if (loadedLangFolders.contains(langPath))
		{
			return getLangByTag(langTag);
		}

		FileHandle langGameFile = GameAssetLoader.loadAsset(langPath, false);
		if (langGameFile == null || !langGameFile.exists())
		{
			return null;
		}

		loadedLangFolders.add(langPath);
		Lang lang = loadLang(json, langTag, langPath.replace("/game.json", ""), langGameFile);

		if (lang != null && lang.fallbackTags != null)
		{
			for (String f : lang.fallbackTags)
			{
				loadLangByTag(json, f);
			}
		}

		return lang;
	}

	private static Lang loadLang(Json json, String langTag, String langPath, FileHandle langGameFile)
	{
		Lang lang = json.fromJson(Lang.class, langGameFile);
		lang.langTag = langTag;
		if (lang.langTag.equalsIgnoreCase(Preferences.chosenLang.getValue()))
		{
			currentLang = lang;
		}
		if (lang.langTag.equalsIgnoreCase(defaultLangTag))
		{
			gameDefaultLang = lang;
		}
		languages.add(lang);

		for (String namespace : GameAssetLoaderUtils.getAllNamespaces())
		{
			GameAssetLoader.forEachAsset(namespace + ":lang/" + langTag, "", (_, f) -> {
				if (f.path().equalsIgnoreCase(langGameFile.path()))
				{
					return;
				}

				var jsonValue = GameAssetLoader.loadJson(f);
				var child = jsonValue.child;
				while (child != null)
				{
					lang.mappedStrings.put(child.name, child.asString());
					child = child.next;
				}
			}, true);
		}

		return lang;
	}

	/** Merges synced remote lang entries and records overrides for rollback on disconnect. */
	public static void loadRemoteLangJson(String langTag, JsonValue jsonValue)
	{
		Lang targetLang = getLangByTag(langTag);
		if (targetLang == null || jsonValue == null)
		{
			return;
		}
		for (JsonValue child = jsonValue.child; child != null; child = child.next)
		{
			if (!child.isString() || "metadata".equals(child.name) || "$schema".equals(child.name))
			{
				continue;
			}
			String key = child.name;
			String val = child.asString();
			if (!targetLang.remoteAddedKeys.contains(key) && !targetLang.remoteBackupStrings.containsKey(key))
			{
				if (targetLang.mappedStrings.containsKey(key))
				{
					targetLang.remoteBackupStrings.put(key, targetLang.mappedStrings.get(key));
				} else
				{
					targetLang.remoteAddedKeys.add(key);
				}
			}
			targetLang.mappedStrings.put(key, val);
		}
	}

	/** Reverts all lang additions and overrides applied during a remote server session. */
	public static void clearRemoteLangStrings()
	{
		for (Lang lang : languages)
		{
			for (String key : lang.remoteAddedKeys)
			{
				lang.mappedStrings.remove(key);
			}
			for (var entry : lang.remoteBackupStrings.entrySet())
			{
				lang.mappedStrings.put(entry.getKey(), entry.getValue());
			}
			lang.remoteAddedKeys.clear();
			lang.remoteBackupStrings.clear();
		}
	}

	private void calculateFallbacks(ObjectSet<Lang> calculatingSet)
	{
		if (fallbackTags == null)
		{
			if (fallBackLanguages == null)
			{
				fallBackLanguages = new Array<>(0);
			}
			return;
		}
		Array<Lang> workingFallbackLangs = new Array<>();
		calculatingSet.add(this);
		for (var f : fallbackTags)
		{
			Lang l = getLangByTag(f);
			if (l == null)
				continue;
			if (!calculatingSet.contains(l))
			{
				l.calculateFallbacks(calculatingSet);
			}
			workingFallbackLangs.add(l);
			if (l.fallBackLanguages != null)
			{
				for (var ff : l.fallBackLanguages)
				{
					workingFallbackLangs.add(ff);
				}
			}
		}
		fallBackLanguages = workingFallbackLangs;
	}

	public static Lang getLangByTag(String tag)
	{
		for (int l = 0; l < languages.size; l++)
		{
			Lang lang = languages.get(l);
			if (lang.langTag.equalsIgnoreCase(tag))
			{
				return lang;
			}
		}
		return null;
	}

	public Lang()
	{
	}

	public static String get(Lang lang, String key)
	{
		if (lang == null)
		{
			return key;
		}
		return lang.getMappedString(key, true);
	}

	public static String get(String key)
	{
		return get(currentLang, key);
	}

	public static String get(String key, Object... args)
	{
		String s = get(key);
		for (int i = 0; i < args.length; i++)
		{
			s = s.replace("{" + i + "}", args[i].toString());
		}
		return s;
	}

	public String getMappedString(String key, boolean checkFallbacks)
	{
		String s = mappedStrings.get(key);

		if (s != null)
		{
			return s;
		}

		if (checkFallbacks)
		{
			for (var f : fallBackLanguages)
			{
				s = f.getMappedString(key, false);
				if (s != null)
					return s;
			}
			if (gameDefaultLang != null)
			{
				s = gameDefaultLang.getMappedString(key, false);
				if (s != null)
					return s;
			}
			return key;
		} else
		{
			return null;
		}
	}

	public String getName()
	{
		return name;
	}

	@Override
	public void write(Json json)
	{
	}

	@Override
	public void read(Json json, JsonValue jsonData)
	{
		var value = jsonData.child;
		while (value != null)
		{
			if (value.name.equals("$schema"))
			{
				value = value.next;
				continue; // No need to store the schema here.
			} else if (value.name.equals("metadata"))
			{
				var metadataValue = value.child;
				while (metadataValue != null)
				{
					switch (metadataValue.name)
					{
					case "name":
						name = metadataValue.asString();
						break;
					case "fallbacks":
						fallbackTags = metadataValue.asStringArray();
						break;
					default:
						break;
					}
					metadataValue = metadataValue.next;
				}
			} else
			{
				mappedStrings.put(value.name, value.asString());
			}
			value = value.next;
		}
	}

	public static Array<Lang> getLanguages()
	{
		return languages;
	}

	public boolean isCurrentLanguage()
	{
		return this == currentLang;
	}

	public void select()
	{
		currentLang = this;
		Preferences.chosenLang.setValue(langTag);
	}

	public static DecimalFormat getPercentFormatter()
	{
		return getPercentFormatter(currentLang);
	}

	public static DecimalFormat getPercentFormatter(Lang lang)
	{
		if (lang.percentFormatter == null)
		{
			String percentFormat = get("formatPercent");
			if (percentFormat == null)
			{
				percentFormat = "#%";
			}
			lang.percentFormatter = new DecimalFormat(percentFormat);
		}
		return lang.percentFormatter;
	}

	public static String getOnOff(boolean isOn)
	{
		if (isOn)
		{
			return get("on_state");
		}
		return get("off_state");
	}
}
