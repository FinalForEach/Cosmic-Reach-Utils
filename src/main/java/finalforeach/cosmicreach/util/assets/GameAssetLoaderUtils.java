package finalforeach.cosmicreach.util.assets;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import finalforeach.cosmicreach.util.Identifier;
import finalforeach.cosmicreach.util.SaveLocation;

public class GameAssetLoaderUtils
{
	public static final ArrayList<String> defaultAssetList = new ArrayList<>();
	private static final Set<String> defaultAssetSet = new HashSet<>();
	private static final List<Identifier> defaultAssetIdentifiers = new ArrayList<>();
	public static final ArrayList<String> defaultNamespaceList = new ArrayList<>();
	private static final Set<String> defaultNamespaceSet = new HashSet<>();

	public static <ASSET_TYPE, FILEHANDLE> ASSET_TYPE get(FILEHANDLE assetFile, Map<FILEHANDLE, ASSET_TYPE> map,
			Function<FILEHANDLE, ASSET_TYPE> instantiator)
	{
		if (assetFile == null)
		{
			return null;
		}
		return map.computeIfAbsent(assetFile, k -> instantiator.apply(k));
	}

	public static Set<String> getAllNamespaces()
	{
		Set<String> namespaces = new HashSet<String>();
        namespaces.addAll(defaultNamespaceList);
		String modAssetFolder = SaveLocation.getSaveFolderLocation() + "/mods/";
		File modAssetRoot = new File(modAssetFolder);
		if(!modAssetRoot.exists()) 
		{
			return namespaces;
		}
		File[] l = modAssetRoot.listFiles();
		if(l == null) 
		{
			return namespaces;
		}

		for (var f : l)
		{
			if (f.isDirectory() && !f.getName().contains(":"))
			{
				namespaces.add(f.getName());
			}
		}
		return namespaces;
	}

	/** Returns true if {@code path} (e.g. {@code base/blocks/...}) is listed in the default asset index. */
	public static boolean hasDefaultAsset(String path)
	{
		return defaultAssetSet.contains(path);
	}

	/** Returns an unmodifiable view of pre-parsed Identifiers for all entries in {@code defaultAssetList}. */
	public static List<Identifier> getDefaultAssetIdentifiers()
	{
		return Collections.unmodifiableList(defaultAssetIdentifiers);
	}

	public static void addAssetList(String[] lines)
	{
		for(String line : lines) 
		{
			if(defaultAssetSet.add(line)) 
			{
				defaultAssetList.add(line);
				int slash = line.indexOf('/');
				if (slash > 0)
				{
					defaultAssetIdentifiers.add(Identifier.of(line.substring(0, slash), line.substring(slash + 1)));
				}
			}
		}
	}

	public static void addAssetList(ArrayList<String> lines)
	{
		addAssetList(lines.toArray(String[]::new));
	}

	public static void addNamespaceList(String[] lines)
	{
		for(String line : lines)
		{
			addNamespace(line);
		}
	}

	public static void addNamespaceList(ArrayList<String> lines)
	{
		for(String line : lines)
		{
			addNamespace(line);
		}
	}

	public static void addNamespace(String namespace)
	{
		if(defaultNamespaceSet.add(namespace))
		{
			defaultNamespaceList.add(namespace);
		}
	}

	static
	{
		addNamespace("base");
	}
}
