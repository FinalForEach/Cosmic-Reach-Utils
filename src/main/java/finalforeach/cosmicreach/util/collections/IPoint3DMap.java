package finalforeach.cosmicreach.util.collections;

import java.util.function.Consumer;


public interface IPoint3DMap<T>
{

	T get(int x, int y, int z);

	void put(T obj, int x, int y, int z);

	T remove(int x, int y, int z);

	void forEach(Consumer<T> consumer);

	int size();

	void clear();

	void forEach(Point3DConsumer<T> consumer);
	
	default boolean isEmpty() 
	{
		return size() == 0;
	}
	
	default boolean notEmpty() 
	{
		return size() != 0;
	}

}