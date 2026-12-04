/* Dependency-source navigation fixture; repository test code, no external library. */
package fixture;

public class Api<T extends Number> {
  public final int field = 7;

  public Api(int value) {}

  public int pick(int value) {
    return value;
  }

  public String pick(String value) {
    return value;
  }

  public T generic(T value) {
    return value;
  }

  public static class Nested {
    public int answer() {
      return 42;
    }
  }
}
