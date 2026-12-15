package finalforeach.cosmicreach.util.collections;

public interface Point3DConsumer<T>
{
	void consume(T obj, int x, int y, int z);
}