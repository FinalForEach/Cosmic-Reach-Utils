package finalforeach.cosmicreach.util.collections;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

public class Point3DMap<T> implements IPoint3DMap<T>
{
	private static final int DEFAULT_CAPACITY = 64;
	private static final int STRIPES = 16;
	private static final int MAX_CAPACITY = 1 << 30;
	private static final VarHandle TABLE_ARRAY = MethodHandles.arrayElementVarHandle(Node[].class);

	private static final class Node<T>
	{
		final int hash;
		final int x;
		final int y;
		final int z;
		final long bornEpoch;
		volatile T val;
		final Node<T> next;

		Node(int hash, int x, int y, int z, T val, Node<T> next, long bornEpoch)
		{
			this.hash = hash;
			this.x = x;
			this.y = y;
			this.z = z;
			this.val = val;
			this.next = next;
			this.bornEpoch = bornEpoch;
		}
	}

	private final Object[] locks = new Object[STRIPES];
	private final Object resizeLock = new Object();
	private final LongAdder count = new LongAdder();
	private final AtomicLong epoch = new AtomicLong(0);
	private volatile Node<T>[] table;

	public Point3DMap()
	{
		this(DEFAULT_CAPACITY);
	}

	@SuppressWarnings("unchecked")
	public Point3DMap(int initialCapacity)
	{
		int cap = tableSizeFor(Math.max(4, initialCapacity));
		this.table = (Node<T>[]) new Node[cap];
		for (int i = 0; i < STRIPES; i++)
		{
			locks[i] = new Object();
		}
	}

	private static int tableSizeFor(int c)
	{
		int n = -1 >>> Integer.numberOfLeadingZeros(c - 1);
	return (n < 0) ? 1 : (n >= MAX_CAPACITY) ? MAX_CAPACITY : n + 1;
	}

	private static int hash(int x, int y, int z)
	{
		int h = x * 0x9E3779B9;
		h = (h ^ y) * 0x85EBCA6B;
		h = (h ^ z) * 0xC2B2AE35;
		return h ^ (h >>> 16);
	}

	@SuppressWarnings("unchecked")
	private static <T> Node<T> getNode(Node<T>[] tab, int idx)
	{
		return (Node<T>) TABLE_ARRAY.getAcquire(tab, idx);
	}

	private static <T> void setNode(Node<T>[] tab, int idx, Node<T> node)
	{
		TABLE_ARRAY.setRelease(tab, idx, node);
	}

	@Override
	public T get(int x, int y, int z)
	{
		int h = hash(x, y, z);
		Node<T>[] tab = this.table;
		int idx = h & (tab.length - 1);
		for (Node<T> e = getNode(tab, idx); e != null; e = e.next)
		{
			if (e.hash == h && e.x == x && e.y == y && e.z == z)
			{
				return e.val;
			}
		}
		return null;
	}

	@Override
	public void put(T obj, int x, int y, int z)
	{
		if (obj == null)
		{
			remove(x, y, z);
			return;
		}
		int h = hash(x, y, z);
		Object stripe = locks[h & (STRIPES - 1)];
		Node<T>[] tab;
		boolean added = false;
		while (true)
		{
			tab = this.table;
			synchronized (stripe)
			{
				if (this.table != tab)
				{
					continue;
				}
				int idx = h & (tab.length - 1);
				Node<T> head = getNode(tab, idx);
				for (Node<T> e = head; e != null; e = e.next)
				{
					if (e.hash == h && e.x == x && e.y == y && e.z == z)
					{
						e.val = obj;
						return;
					}
				}
				setNode(tab, idx, new Node<>(h, x, y, z, obj, head, epoch.get()));
				count.increment();
				added = true;
				break;
			}
		}
		if (added && count.sum() > ((long) tab.length * 3L) >>> 2)
		{
			tryResize(tab);
		}
	}

	@Override
	public T remove(int x, int y, int z)
	{
		int h = hash(x, y, z);
		Object stripe = locks[h & (STRIPES - 1)];
		while (true)
		{
			Node<T>[] tab = this.table;
			synchronized (stripe)
			{
				if (this.table != tab)
				{
					continue;
				}
				int idx = h & (tab.length - 1);
				Node<T> head = getNode(tab, idx);
				Node<T> target = null;
				for (Node<T> e = head; e != null; e = e.next)
				{
					if (e.hash == h && e.x == x && e.y == y && e.z == z)
					{
						target = e;
						break;
					}
				}
				if (target == null)
				{
					return null;
				}
				T oldVal = target.val;
				Node<T> newHead = target.next;
				if (target != head)
				{
					// Copy only the short prefix before target so concurrent lock-free readers
					// traversing the old chain continue to see immutable next pointers.
					newHead = rebuildPrefix(head, target, target.next);
				}
				setNode(tab, idx, newHead);
				count.decrement();
				return oldVal;
			}
		}
	}

	private static <T> Node<T> rebuildPrefix(Node<T> cur, Node<T> target, Node<T> tail)
	{
		if (cur == target)
		{
			return tail;
		}
		return new Node<>(cur.hash, cur.x, cur.y, cur.z, cur.val, rebuildPrefix(cur.next, target, tail), cur.bornEpoch);
	}

	private void tryResize(Node<T>[] expectedTab)
	{
		if (expectedTab.length >= MAX_CAPACITY)
		{
			return;
		}
		synchronized (resizeLock)
		{
			if (this.table != expectedTab)
			{
				return;
			}
			acquireStripesAndResize(0, expectedTab);
		}
	}

	@SuppressWarnings("unchecked")
	private void acquireStripesAndResize(int stripeIdx, Node<T>[] oldTab)
	{
		if (stripeIdx < STRIPES)
		{
			synchronized (locks[stripeIdx])
			{
				acquireStripesAndResize(stripeIdx + 1, oldTab);
			}
			return;
		}
		int oldCap = oldTab.length;
		int newCap = oldCap << 1;
		Node<T>[] newTab = (Node<T>[]) new Node[newCap];
		int mask = newCap - 1;
		for (int i = 0; i < oldCap; i++)
		{
			for (Node<T> e = oldTab[i]; e != null; e = e.next)
			{
				int idx = e.hash & mask;
				newTab[idx] = new Node<>(e.hash, e.x, e.y, e.z, e.val, newTab[idx], e.bornEpoch);
			}
		}
		this.table = newTab;
	}

	@Override
	public void forEach(Consumer<T> consumer)
	{
		long startEpoch = epoch.incrementAndGet();
		Node<T>[] tab = this.table;
		for (int i = 0; i < tab.length; i++)
		{
			for (Node<T> e = getNode(tab, i); e != null; e = e.next)
			{
				if (e.bornEpoch >= startEpoch)
				{
					continue;
				}
				T v = e.val;
				if (v != null)
				{
					consumer.accept(v);
				}
			}
		}
	}

	@Override
	public void forEach(Point3DConsumer<T> consumer)
	{
		long startEpoch = epoch.incrementAndGet();
		Node<T>[] tab = this.table;
		for (int i = 0; i < tab.length; i++)
		{
			for (Node<T> e = getNode(tab, i); e != null; e = e.next)
			{
				if (e.bornEpoch >= startEpoch)
				{
					continue;
				}
				T v = e.val;
				if (v != null)
				{
					consumer.consume(v, e.x, e.y, e.z);
				}
			}
		}
	}

	@Override
	public int size()
	{
		long s = count.sum();
		return s <= 0 ? 0 : (s >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) s);
	}

	@Override
	public void clear()
	{
		synchronized (resizeLock)
		{
			acquireStripesAndClear(0);
		}
	}

	@SuppressWarnings("unchecked")
	private void acquireStripesAndClear(int stripeIdx)
	{
		if (stripeIdx < STRIPES)
		{
			synchronized (locks[stripeIdx])
			{
				acquireStripesAndClear(stripeIdx + 1);
			}
			return;
		}
		this.table = (Node<T>[]) new Node[DEFAULT_CAPACITY];
		count.reset();
	}
}
