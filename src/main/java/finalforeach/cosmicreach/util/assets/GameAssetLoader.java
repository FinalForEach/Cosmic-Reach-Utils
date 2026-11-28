package finalforeach.cosmicreach.util.assets;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import finalforeach.cosmicreach.util.Identifier;
import finalforeach.cosmicreach.util.SaveLocation;
import finalforeach.cosmicreach.util.logging.AnsiColours;
import finalforeach.cosmicreach.util.logging.Logger;

public class GameAssetLoader
{
	public static class InMemoryFileHandle extends FileHandle
	{
		private final String virtualPath;
		private final byte[] data;

		public InMemoryFileHandle(String virtualPath, byte[] data)
		{
			super(virtualPath);
			this.virtualPath = virtualPath.replace("\\", "/");
			this.data = data;
		}

		@Override
		public InputStream read()
		{
			return new ByteArrayInputStream(data);
		}

		@Override
		public byte[] readBytes()
		{
			return data;
		}

		@Override
		public String readString()
		{
			return new String(data, StandardCharsets.UTF_8);
		}

		@Override
		public String readString(String charset)
		{
			return new String(data, Charset.forName(charset));
		}

		@Override
		public boolean exists()
		{
			return true;
		}

		@Override
		public boolean isDirectory()
		{
			return false;
		}

		@Override
		public long length()
		{
			return data.length;
		}

		@Override
		public String path()
		{
			return virtualPath;
		}

		@Override
		public String name()
		{
			int idx = virtualPath.lastIndexOf('/');
			return idx >= 0 ? virtualPath.substring(idx + 1) : virtualPath;
		}

		@Override
		public String extension()
		{
			String n = name();
			int dot = n.lastIndexOf('.');
			return dot == -1 ? "" : n.substring(dot + 1);
		}

		@Override
		public String nameWithoutExtension()
		{
			String n = name();
			int dot = n.lastIndexOf('.');
			return dot == -1 ? n : n.substring(0, dot);
		}

		@Override
		public boolean equals(Object obj)
		{
			return this == obj;
		}

		@Override
		public int hashCode()
		{
			return System.identityHashCode(this);
		}
	}

	private static final WeakHashMap<Identifier, FileHandle> locationCache = new WeakHashMap<Identifier, FileHandle>();
	private static final ConcurrentHashMap<Identifier, FileHandle> REMOTE_ASSETS = new ConcurrentHashMap<>();
	private static final JsonReader JSON_READER = new JsonReader();

	static
	{
		GameAssetLoaderUtils.addAssetList(Gdx.files.internal("assets.txt").readString().split("\n"));
	}

	private static final HashMap<String, FileHandle> ALL_ASSETS = new HashMap<>();

	public static <ASSET_TYPE> ASSET_TYPE getAssetOfType(GameAssetCache<ASSET_TYPE> assetCache, String fileName)
	{
		return GameAssetLoaderUtils.get(loadAsset(fileName), assetCache.allAssetsOfType, assetCache.instantiator);
	}

	public static <ASSET_TYPE> ASSET_TYPE getAssetOfType(GameAssetCache<ASSET_TYPE> assetCache, Identifier location)
	{
		return GameAssetLoaderUtils.get(loadAsset(location), assetCache.allAssetsOfType, assetCache.instantiator);
	}

	public static JsonValue loadJson(String path)
	{
		return JSON_READER.parse(loadAsset(path));
	}

	public static JsonValue loadJson(Identifier identifier)
	{
		return JSON_READER.parse(loadAsset(identifier));
	}

	public static JsonValue loadJson(FileHandle fileHandle)
	{
		return JSON_READER.parse(fileHandle);
	}

	public static FileHandle loadAsset(String fileName)
	{
		return loadAsset(fileName, true);
	}

	public static FileHandle loadAsset(String fileName, boolean warnIfNull)
	{
		synchronized (ALL_ASSETS)
		{
			FileHandle asset = ALL_ASSETS.get(fileName);
			if (asset != null)
			{
				return asset;
			}
			Identifier location = Identifier.of(fileName);
			asset = loadAsset(location, warnIfNull);
			ALL_ASSETS.put(fileName, asset);
			return asset;
		}
	}

	public static void clearAssetCache()
	{
		synchronized (locationCache)
		{
			locationCache.clear();
		}
		synchronized (ALL_ASSETS)
		{
			ALL_ASSETS.clear();
		}
	}

	/** Registers a remote asset only if it differs from the local file, avoiding unnecessary reloads. */
	public static boolean registerRemoteAssetIfDifferent(Identifier location, byte[] bytes)
	{
		FileHandle local = loadLocalAsset(location, false);
		if (local != null && local.exists())
		{
			byte[] localBytes = local.readBytes();
			if (Arrays.equals(localBytes, bytes))
			{
				return false;
			}
		}
		REMOTE_ASSETS.put(location, new InMemoryFileHandle(location.toPath(), bytes));
		synchronized (locationCache)
		{
			locationCache.remove(location);
		}
		synchronized (ALL_ASSETS)
		{
			ALL_ASSETS.clear();
		}
		return true;
	}

	public static boolean hasRemoteAssets()
	{
		return !REMOTE_ASSETS.isEmpty();
	}

	public static void clearRemoteAssets()
	{
		REMOTE_ASSETS.clear();
		clearAssetCache();
	}

	public static FileHandle loadAsset(Identifier location)
	{
		return loadAsset(location, true);
	}

	public static FileHandle loadAsset(Identifier location, boolean warnIfNull)
	{
		FileHandle remote = REMOTE_ASSETS.get(location);
		if (remote != null)
		{
			return remote;
		}

		synchronized (locationCache)
		{
			var cached = locationCache.get(location);
			if (cached != null)
			{
				return cached;
			}
		}

		FileHandle local = loadLocalAsset(location, warnIfNull);
		if (local != null)
		{
			synchronized (locationCache)
			{
				locationCache.put(location, local);
			}
		}
		return local;
	}

	public static FileHandle loadLocalAsset(Identifier location, boolean warnIfNull)
	{
		FileHandle modLocationFile = Gdx.files
				.absolute(SaveLocation.getSaveFolderLocation() + "/mods/" + location.toPath());
		if (modLocationFile.exists())
		{
			Logger.info("Loading " + AnsiColours.CYAN + "\"" + location.getName() + "\"" + AnsiColours.RESET
					+ " from Mods Folder");
			return modLocationFile;
		}

		FileHandle classpathLocationFile = Gdx.files
				.classpath("assets/%s/%s".formatted(location.getNamespace(), location.getName()));
		if (classpathLocationFile.exists())
		{
			Logger.info("Loading " + AnsiColours.PURPLE + "\"" + location.getName() + "\"" + AnsiColours.RESET
					+ " from Java Mod " + AnsiColours.GREEN + "\"" + location.getNamespace() + "\""
					+ AnsiColours.WHITE);
			return classpathLocationFile;
		}

		FileHandle vanillaLocationFile = Gdx.files.internal(location.toPath());
		if (vanillaLocationFile.exists())
		{
			Logger.info("Loading " + AnsiColours.YELLOW + "\"" + location.getName() + "\"" + AnsiColours.RESET
					+ " from the base game");
			return vanillaLocationFile;
		}

		if (warnIfNull)
		{
			Logger.warn("Cannot find the resource " + location + " (Expected path: " + location.toPath() + ")");
		}
		return null;
	}

	/** Iterates over all files matching any extension in {@code extensions} under the local mods folder. */
	public static void forEachModAsset(String[] extensions, BiConsumer<Identifier, FileHandle> assetConsumer)
	{
		FileHandle modsRoot = Gdx.files.absolute(SaveLocation.getSaveFolderLocation() + "/mods/");
		if (modsRoot == null || !modsRoot.exists() || !modsRoot.isDirectory())
		{
			return;
		}
		for (FileHandle modFolder : modsRoot.list())
		{
			if (!modFolder.isDirectory() || modFolder.name().contains(":"))
			{
				continue;
			}
			String namespace = modFolder.name();
			String modRootPath = modFolder.path().replace("\\", "/");
			if (!modRootPath.endsWith("/"))
			{
				modRootPath += "/";
			}
			Array<FileHandle> stack = new Array<>(modFolder.list());
			while (!stack.isEmpty())
			{
				FileHandle asset = stack.pop();
				if (asset.isDirectory())
				{
					stack.addAll(asset.list());
					continue;
				}
				String assetPath = asset.path().replace("\\", "/");
				if (!assetPath.startsWith(modRootPath))
				{
					continue;
				}
				String relative = assetPath.substring(modRootPath.length());
				String lower = relative.toLowerCase();
				boolean matches = false;
				for (String ext : extensions)
				{
					if (lower.endsWith(ext))
					{
						matches = true;
						break;
					}
				}
				if (matches)
				{
					assetConsumer.accept(Identifier.of(namespace, relative), asset);
				}
			}
		}
	}

	public static void forEachAsset(String prefix, String extension, BiConsumer<String, FileHandle> assetConsumer)
	{
		forEachAsset(prefix, extension, assetConsumer, false);
	}

	public static void forEachAsset(String prefix, String extension, BiConsumer<String, FileHandle> assetConsumer,
			boolean includeDirectories)
	{
		Set<Identifier> allPaths = new HashSet<>();
		Set<Identifier> moddedPaths = new HashSet<>();

		for (var assetPath : GameAssetLoaderUtils.defaultAssetList)
		{
			String[] splitPath = assetPath.split("/");
			if (assetPath.startsWith(splitPath[0] + "/" + prefix.replaceFirst(splitPath[0] + ":", ""))
					&& assetPath.endsWith(extension))
			{
				allPaths.add(Identifier.of(splitPath[0], assetPath.replaceFirst(splitPath[0] + "/", "")));
			}
		}

		String modAssetFolder = SaveLocation.getSaveFolderLocation() + "/mods/";
		String modAssetRoot = Gdx.files.absolute(modAssetFolder).path().replace("\\", "/");
		for (var modFolder : Gdx.files.absolute(modAssetRoot).list())
		{
			if (!modFolder.isDirectory() && !includeDirectories)
			{
				continue;
			}

			String postPrefix = prefix;

			if (prefix.startsWith(modFolder.file().getName() + ":"))
			{
				postPrefix = prefix.substring(modFolder.file().getName().length() + 1);
			}

			String modPrefix = modFolder + "/" + postPrefix;
			modPrefix = modPrefix.replace("\\", "/");
			Array<FileHandle> assetList = new Array<>(Gdx.files.absolute(modPrefix).list());
			while (!assetList.isEmpty())
			{
				var asset = assetList.pop();
				var assetPath = asset.path().replace("\\", "/").replace(modAssetRoot, "");
				if (assetPath.startsWith("/"))
				{
					assetPath = assetPath.substring(1);
				}
				String namespace = modFolder.name();
				String name = assetPath.replaceFirst(Pattern.quote(namespace + "/"), "");
				if (name.startsWith(postPrefix) && assetPath.endsWith(extension))
				{
					moddedPaths.add(Identifier.of(namespace, name));
				}

				if (asset.isDirectory())
				{
					assetList.addAll(asset.list());
				}
			}
		}

		allPaths.addAll(moddedPaths);
		for (Identifier path : allPaths)
		{
			assetConsumer.accept(path.toString(), loadAsset(path));
		}
	}
}
