# com.google.crypto.tink (Unterbau von androidx.security.crypto) referenziert JSR-305-Annotationen,
# die nur zur Kompilierzeit existieren und zur Laufzeit fehlen dürfen.
-dontwarn javax.annotation.**

# ical4j nutzt slf4j nur als optionale Logging-Fassade ohne Binding auf Android.
-dontwarn org.slf4j.**

# ical4j lädt seine Parser-/Generator-Factories über ServiceLoader (META-INF/services); die
# konkreten Implementierungsklassen werden sonst von R8 als unbenutzt entfernt, obwohl sie zur
# Laufzeit reflektiv geladen werden.
-keep class net.fortuna.ical4j.data.** { *; }
-keep class net.fortuna.ical4j.model.** { *; }

# ical4j bietet optional eine Groovy-Builder-DSL (ContentBuilder/CalendarFactory) an – wir nutzen
# nur die reine Java/Kotlin-API, Groovy ist keine tatsächliche Laufzeitabhängigkeit.
-dontwarn groovy.**
-dontwarn org.codehaus.groovy.**

# org.joda.convert.ToString ist eine reine Kompilierzeit-Annotation von threeten-extra
# (org.threeten.extra.Interval), ohne Laufzeitwirkung.
-dontwarn org.joda.convert.**

# java.time.zone.ZoneRulesProvider ist Teil eines optionalen SPI-Mechanismus, den ical4j nur für
# eigene, hier ungenutzte Zeitzonen-Provider anbietet – Android liefert Zeitzonendaten über einen
# eigenen Mechanismus, nicht über dieses SPI.
-dontwarn java.time.zone.ZoneRulesProvider

# java.beans.Transient existiert auf Android nicht (java.beans-Paket fehlt); wird nur von der
# optionalen Groovy-MetaClass-Anbindung referenziert, die wir nicht nutzen.
-dontwarn java.beans.Transient

# SQLCipher (net.zetetic:sqlcipher-android) ruft Java-Klassen per JNI auf; die Bibliothek bringt
# eigene Consumer-Regeln mit – hier zusätzlich explizit, damit ein Wegfall dort nicht still zu
# "NoSuchMethodError" beim ersten Datenbankzugriff im Release-Build führt.
-keep,includedescriptorclasses class net.zetetic.database.** { *; }
-keep,includedescriptorclasses interface net.zetetic.database.** { *; }
