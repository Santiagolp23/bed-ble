// Minimal JUnit 4 runner for the offline fast tier (JUnitCore needs hamcrest, which we can't download).
// Supports @Test, @Before, @After. Usage: kotlin JUnitLiteKt <class>...
import java.lang.reflect.InvocationTargetException

fun main(args: Array<String>) {
    var run = 0
    val failures = mutableListOf<String>()
    for (name in args) {
        val cls = Class.forName(name)
        val methods = cls.methods.sortedBy { it.name }
        fun annotated(a: String) = methods.filter { m -> m.annotations.any { it.annotationClass.qualifiedName == a } }
        val before = annotated("org.junit.Before")
        val after = annotated("org.junit.After")
        for (t in annotated("org.junit.Test")) {
            run++
            val inst = cls.getDeclaredConstructor().newInstance()
            try {
                before.forEach { it.invoke(inst) }
                try { t.invoke(inst) } finally { after.forEach { it.invoke(inst) } }
            } catch (e: InvocationTargetException) {
                val c = e.targetException
                val at = c.stackTrace.firstOrNull { it.className.startsWith(cls.name) }
                failures += "✗ ${cls.simpleName}.${t.name}: $c${at?.let { " (${it.fileName}:${it.lineNumber})" } ?: ""}"
            }
        }
    }
    failures.forEach(::println)
    println(if (failures.isEmpty()) "OK ($run tests)" else "FAILED ${failures.size} of $run tests")
    if (failures.isNotEmpty()) kotlin.system.exitProcess(1)
}
