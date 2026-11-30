package finalforeach.cosmicreach.util.assets;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import finalforeach.cosmicreach.util.Identifier;
import finalforeach.cosmicreach.util.SaveLocation;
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
			if (asset != null)
			{
				ALL_ASSETS.put(fileName, asset);
			}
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
		synchronized (MOD_INDEX_LOCK)
		{
			cachedModIdentifiers = null;
			cachedModPathSet = null;
		}
		synchronized (CLASSPATH_INDEX_LOCK)
		{
			cachedClasspathAssetPaths = null;
			classpathIndexAvailable = false;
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

	private static final Object MOD_INDEX_LOCK = new Object();
	private static volatile List<Identifier> cachedModIdentifiers;
	private static volatile Set<String> cachedModPathSet;

	private static void ensureModIndex()
	{
		if (cachedModIdentifiers != null && cachedModPathSet != null)
		{
			return;
		}
		synchronized (MOD_INDEX_LOCK)
		{
			if (cachedModIdentifiers != null && cachedModPathSet != null)
			{
				return;
			}
			List<Identifier> ids = new ArrayList<>();
			Set<String> pathSet = new HashSet<>();
			FileHandle modsRoot = Gdx.files.absolute(SaveLocation.getSaveFolderLocation() + "/mods/");
			if (modsRoot != null && modsRoot.exists() && modsRoot.isDirectory())
			{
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
						Identifier id = Identifier.of(namespace, relative);
						ids.add(id);
						pathSet.add(id.toPath());
					}
				}
			}
			cachedModIdentifiers = ids;
			cachedModPathSet = pathSet;
		}
	}

	private static final Object CLASSPATH_INDEX_LOCK = new Object();
	private static volatile Set<String> cachedClasspathAssetPaths;
	private static volatile boolean classpathIndexAvailable;

	private static void ensureClasspathIndex()
	{
		if (cachedClasspathAssetPaths != null)
		{
			return;
		}
		synchronized (CLASSPATH_INDEX_LOCK)
		{
			if (cachedClasspathAssetPaths != null)
			{
				return;
			}
			Set<String> pathSet = new HashSet<>();
			boolean available = false;
			try
			{
				ClassLoader cl = GameAssetLoader.class.getClassLoader();
				if (cl != null)
				{
					Enumeration<URL> urls = cl.getResources("assets");
					while (urls.hasMoreElements())
					{
						collectClasspathAssetsFromUrl(urls.nextElement(), pathSet);
					}
					available = true;
				}
			} catch (Throwable t)
			{
				available = false;
			}
			classpathIndexAvailable = available;
			cachedClasspathAssetPaths = pathSet;
		}
	}

	private static void collectClasspathAssetsFromUrl(URL url, Set<String> out) throws Exception
	{
		String protocol = url.getProtocol();
		if ("file".equals(protocol))
		{
			collectFilesRelative(new File(url.toURI()), "", out);
		} else if ("jar".equals(protocol))
		{
			collectJarAssets(url, out);
		}
	}

	private static void collectJarAssets(URL url, Set<String> out) throws Exception
	{
		JarURLConnection conn = (JarURLConnection) url.openConnection();
		conn.setUseCaches(false);
		try (JarFile jar = conn.getJarFile())
		{
			Enumeration<JarEntry> entries = jar.entries();
			while (entries.hasMoreElements())
			{
				JarEntry entry = entries.nextElement();
				String name = entry.getName();
				if (!entry.isDirectory() && name.startsWith("assets/"))
				{
					out.add(name.substring("assets/".length()));
				}
			}
		}
	}

	private static void collectFilesRelative(File dir, String prefix, Set<String> out)
	{
		File[] children = dir.listFiles();
		if (children == null)
		{
			return;
		}
		for (File child : children)
		{
			String rel = prefix.isEmpty() ? child.getName() : prefix + "/" + child.getName();
			if (child.isDirectory())
			{
				collectFilesRelative(child, rel, out);
			} else
			{
				out.add(rel);
			}
		}
	}

	/** Returns true if an asset is known to exist in remote, mod, classpath, or default indices. */
	public static boolean hasAsset(Identifier location)
	{
		if (REMOTE_ASSETS.containsKey(location))
		{
			return true;
		}
		String path = location.toPath();
		ensureModIndex();
		if (cachedModPathSet.contains(path))
		{
			return true;
		}
		if (GameAssetLoaderUtils.hasDefaultAsset(path))
		{
			return true;
		}
		ensureClasspathIndex();
		if (classpathIndexAvailable)
		{
			return cachedClasspathAssetPaths.contains(path);
		}
		return loadAsset(location, false) != null;
	}

	public static FileHandle loadLocalAsset(Identifier location, boolean warnIfNull)
	{
		String locationPath = location.toPath();

		ensureModIndex();
		if (cachedModPathSet.contains(locationPath))
		{
			FileHandle modLocationFile = Gdx.files.absolute(SaveLocation.getSaveFolderLocation() + "/mods/" + locationPath);
			if (modLocationFile.exists())
			{
				return modLocationFile;
			}
		}

		ensureClasspathIndex();
		boolean cpHitInIndex = classpathIndexAvailable && cachedClasspathAssetPaths.contains(locationPath);
		if (cpHitInIndex || !classpathIndexAvailable)
		{
			FileHandle classpathLocationFile = Gdx.files.classpath("assets/" + locationPath);
			if (classpathLocationFile.exists())
			{
				return classpathLocationFile;
			}
		}

		FileHandle vanillaLocationFile = Gdx.files.internal(locationPath);
		if (GameAssetLoaderUtils.hasDefaultAsset(locationPath) || vanillaLocationFile.exists())
		{
			return vanillaLocationFile;
		}

		if (warnIfNull)
		{
			Logger.warn("Cannot find the resource " + location + " (Expected path: " + locationPath + ")");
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

	/** Collects all asset Identifiers matching {@code prefix} and {@code extension} without opening files. */
	private static Set<Identifier> collectMatchingAssetPaths(String prefix, String extension)
	{
		String filterNamespace = null;
		String postPrefix = prefix;
		int colon = prefix.indexOf(':');
		if (colon > 0)
		{
			filterNamespace = prefix.substring(0, colon);
			postPrefix = prefix.substring(colon + 1);
		}

		Set<Identifier> allPaths = new HashSet<>();
		for (Identifier id : GameAssetLoaderUtils.getDefaultAssetIdentifiers())
		{
			if ((filterNamespace == null || id.getNamespace().equals(filterNamespace))
					&& id.getName().startsWith(postPrefix) && id.getName().endsWith(extension))
			{
				allPaths.add(id);
			}
		}

		ensureModIndex();
		for (Identifier id : cachedModIdentifiers)
		{
			if ((filterNamespace == null || id.getNamespace().equals(filterNamespace))
					&& id.getName().startsWith(postPrefix) && id.getName().endsWith(extension))
			{
				allPaths.add(id);
			}
		}
		return allPaths;
	}

	/** Iterates over matching asset Identifiers without loading their FileHandles. */
	public static void forEachAssetPath(String prefix, String extension, Consumer<Identifier> pathConsumer)
	{
		Set<Identifier> allPaths = collectMatchingAssetPaths(prefix, extension);
		for (Identifier path : allPaths)
		{
			pathConsumer.accept(path);
		}
	}

	public static void forEachAsset(String prefix, String extension, BiConsumer<String, FileHandle> assetConsumer)
	{
		forEachAsset(prefix, extension, assetConsumer, false);
	}

	public static void forEachAsset(String prefix, String extension, BiConsumer<String, FileHandle> assetConsumer,
			boolean includeDirectories)
	{
		Set<Identifier> allPaths = collectMatchingAssetPaths(prefix, extension);
		for (Identifier path : allPaths)
		{
			assetConsumer.accept(path.toString(), loadAsset(path));
		}
	}
}
