package com.cinepr.metadata

import com.cinepr.core.Title
import com.cinepr.core.tr

enum class SagaGenre {
    HEROES, ACTION, ADVENTURE, SCIFI, FAMILY, HORROR, COMEDY, DRAMA;

    val label: String
        get() = when (this) {
            HEROES -> tr("Superhéroes", "Superheroes")
            ACTION -> tr("Acción", "Action")
            ADVENTURE -> tr("Aventura", "Adventure")
            SCIFI -> tr("Ciencia ficción y fantasía", "Sci-fi and fantasy")
            FAMILY -> tr("Animación y familia", "Animation and family")
            HORROR -> tr("Terror", "Horror")
            COMEDY -> tr("Comedia", "Comedy")
            DRAMA -> tr("Clásicos y drama", "Classics and drama")
        }
}

/**
 * Una saga de la portada. No guarda la lista de películas: se pide a TMDb, que la mantiene al día.
 *
 * TMDb a veces reparte una historia en varias colecciones o deja fuera los derivados. Por eso una
 * saga puede unir varias [collections] y sumar películas sueltas en [extras] ("Título|año").
 */
data class SagaDef(
    val genre: SagaGenre,
    val collections: List<String>,
    val extras: List<String> = emptyList(),
    /** Nombre propio en las sagas unidas; null = el que da TMDb. */
    val customName: String? = null,
) {
    val key: String get() = (customName ?: collections.first()).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
    val fallbackName: String get() = customName ?: SagaNames.clean(collections.first())
}

data class SagaMovie(val title: Title, val released: Boolean)

data class Saga(val name: String, val overview: String, val poster: String?, val backdrop: String?, val movies: List<SagaMovie>)

/** Resultado de buscar una saga por nombre. */
data class SagaHit(val id: Int, val name: String, val poster: String?)

object SagaNames {
    private val word = Regex("""\s*[-–:]?\s*[(\[]?\b(la\s+)?(colecci[oó]n|collection|saga)\b[)\]]?\s*$""", RegexOption.IGNORE_CASE)
    private val prefix = Regex("""^(la\s+)?colecci[oó]n\s+(de\s+)?[-–:]?\s*""", RegexOption.IGNORE_CASE)

    /** "Toy Story - Colección" pasa a "Toy Story". */
    fun clean(name: String): String = name.replace(word, "").replace(prefix, "").trim().ifEmpty { name }

    private fun plain(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /**
     * Elige la colección buscada. Con nombres de una sola palabra ("It", "Cars") se exige que empiece
     * igual, porque el primer resultado puede ser otra cosa: mejor una saga de menos que una equivocada.
     */
    internal fun pick(hits: List<TmdbCollectionHit>, query: String): TmdbCollectionHit? {
        val wanted = plain(query)
        val base = plain(clean(query))
        hits.firstOrNull { plain(it.name) == wanted }?.let { return it }
        hits.firstOrNull { plain(clean(it.name)) == base }?.let { return it }
        hits.firstOrNull { plain(it.name).startsWith("$base ") }?.let { return it }
        return if (base.removePrefix("the ").contains(' ')) hits.firstOrNull() else null
    }
}

object SagaCatalog {
    private fun of(genre: SagaGenre, vararg names: String) = names.map { SagaDef(genre, listOf("$it Collection")) }

    private fun joined(genre: SagaGenre, name: String, collections: List<String>, vararg extras: String) =
        SagaDef(genre, collections.map { "$it Collection" }, extras.toList(), name)

    val all: List<SagaDef> = buildList {
        val h = SagaGenre.HEROES
        add(
            joined(
                h, "Universo Marvel",
                listOf(
                    "Iron Man", "Captain America", "Thor", "The Avengers", "Guardians of the Galaxy", "Ant-Man", "Black Panther",
                    "Doctor Strange", "Spider-Man (Avengers)", "Captain Marvel",
                ),
                "The Incredible Hulk|2008", "Black Widow|2021", "Shang-Chi and the Legend of the Ten Rings|2021", "Eternals|2021",
                "Deadpool & Wolverine|2024", "Thunderbolts*|2025", "The Fantastic Four: First Steps|2025",
            ),
        )
        add(joined(h, "Spider-Man", listOf("Spider-Man", "The Amazing Spider-Man", "Spider-Man (Avengers)", "Spider-Man: Spider-Verse")))
        add(joined(h, "X-Men", listOf("X-Men", "The Wolverine", "Deadpool"), "The New Mutants|2020"))
        addAll(
            of(
                h, "The Avengers", "Iron Man", "Captain America", "Thor", "Guardians of the Galaxy", "Ant-Man", "Black Panther", "Doctor Strange",
                "Deadpool", "The Dark Knight", "Batman", "Superman", "Venom", "Hellboy", "Kick-Ass", "Blade", "Aquaman", "Shazam!", "Wonder Woman", "Fantastic Four",
            ),
        )

        val a = SagaGenre.ACTION
        add(joined(a, "Rápidos y furiosos", listOf("The Fast and the Furious"), "Fast & Furious Presents: Hobbs & Shaw|2019"))
        add(joined(a, "John Wick", listOf("John Wick"), "Ballerina|2025"))
        addAll(
            of(
                a, "Mission: Impossible", "James Bond", "The Bourne", "Die Hard", "Lethal Weapon", "Rambo", "The Expendables", "Taken", "The Equalizer",
                "Bad Boys", "Rush Hour", "The Transporter", "Kill Bill", "Mad Max", "The Matrix", "The Terminator", "Olympus Has Fallen", "Jack Reacher",
                "Top Gun", "Kingsman", "Extraction", "Sicario", "The Raid", "Ip Man", "Police Story", "Ong Bak", "Den of Thieves", "Crank", "Machete",
            ),
        )

        val v = SagaGenre.ADVENTURE
        addAll(
            of(
                v, "Indiana Jones", "Pirates of the Caribbean", "National Treasure", "Jumanji", "The Mummy", "Sherlock Holmes", "Ocean's", "Now You See Me",
                "The Hunger Games", "Divergent", "The Maze Runner", "Night at the Museum", "Tomb Raider", "The Scorpion King", "Enola Holmes", "Knives Out",
            ),
        )

        val s = SagaGenre.SCIFI
        add(joined(s, "Star Wars", listOf("Star Wars"), "Rogue One: A Star Wars Story|2016", "Solo: A Star Wars Story|2018"))
        add(joined(s, "Tierra Media", listOf("The Hobbit", "The Lord of the Rings")))
        add(joined(s, "El planeta de los simios", listOf("Planet of the Apes (Original)", "Planet of the Apes (Reboot)"), "Planet of the Apes|2001"))
        add(joined(s, "Transformers", listOf("Transformers"), "Bumblebee|2018", "Transformers One|2024"))
        add(
            joined(
                s, "MonsterVerse", listOf("MonsterVerse"),
                "Godzilla|2014", "Kong: Skull Island|2017", "Godzilla: King of the Monsters|2019", "Godzilla vs. Kong|2021", "Godzilla x Kong: The New Empire|2024",
            ),
        )
        addAll(
            of(
                s, "Harry Potter", "Fantastic Beasts", "Jurassic Park", "Back to the Future", "Alien", "Predator", "Alien vs. Predator", "The Chronicles of Narnia",
                "Avatar", "Dune", "Men in Black", "Independence Day", "Pacific Rim", "Tron", "The Twilight", "Ghostbusters", "Blade Runner", "RoboCop",
                "The Chronicles of Riddick", "Underworld", "Resident Evil", "Percy Jackson", "Star Trek: Alternate Reality",
            ),
        )

        val f = SagaGenre.FAMILY
        add(joined(f, "Mi villano favorito y los Minions", listOf("Despicable Me", "Minions")))
        add(joined(f, "Shrek y el Gato con Botas", listOf("Shrek", "Puss in Boots")))
        add(joined(f, "Toy Story", listOf("Toy Story"), "Lightyear|2022"))
        addAll(
            of(
                f, "Ice Age", "Cars", "Finding Nemo", "The Incredibles", "Kung Fu Panda", "Madagascar", "How to Train Your Dragon", "Frozen", "Monsters, Inc.",
                "Hotel Transylvania", "The Lion King", "Inside Out", "Moana", "Zootopia", "The Secret Life of Pets", "Sing", "Rio", "Trolls", "The Boss Baby",
                "Cloudy with a Chance of Meatballs", "Home Alone", "Paddington", "Sonic the Hedgehog", "The Smurfs", "Stuart Little", "Wreck-It Ralph",
                "The Lego Movie", "Spy Kids", "Teenage Mutant Ninja Turtles", "The Croods", "Happy Feet", "Aladdin", "The Santa Clause", "Diary of a Wimpy Kid",
            ),
        )

        val t = SagaGenre.HORROR
        add(joined(t, "El Conjuro", listOf("The Conjuring", "Annabelle", "The Nun"), "The Curse of La Llorona|2019"))
        addAll(
            of(
                t, "Insidious", "Sinister", "Scream", "Saw", "Halloween", "A Nightmare on Elm Street", "Friday the 13th", "The Texas Chainsaw Massacre", "Child's Play",
                "Final Destination", "Paranormal Activity", "The Purge", "It", "A Quiet Place", "Evil Dead", "The Exorcist", "Hellraiser", "Terrifier", "Smile",
                "28 Days Later", "Don't Breathe", "Jaws", "The Ring", "The Grudge", "Jeepers Creepers", "Wrong Turn", "I Know What You Did Last Summer",
                "The Strangers", "Escape Room", "X", "Ouija", "[REC]", "Happy Death Day", "The Omen", "The Hills Have Eyes",
            ),
        )

        val c = SagaGenre.COMEDY
        addAll(
            of(
                c, "Meet the Parents", "The Hangover", "American Pie", "Austin Powers", "Scary Movie", "Ace Ventura", "21 Jump Street", "Ted", "Zombieland", "Anchorman",
                "Dumb and Dumber", "Pitch Perfect", "Grown Ups", "Daddy's Home", "Jackass", "Police Academy", "Legally Blonde", "Bridget Jones", "Mamma Mia!",
                "Beverly Hills Cop", "Big Momma's House", "Friday", "The Naked Gun", "Johnny English",
            ),
        )

        val d = SagaGenre.DRAMA
        add(joined(d, "Rocky y Creed", listOf("Rocky", "Creed")))
        addAll(of(d, "The Godfather", "Before...", "Dirty Harry", "The Karate Kid", "Gremlins", "Step Up", "Fifty Shades", "After", "To All the Boys I've Loved Before", "The Kissing Booth"))
    }.distinctBy { it.key }

    fun byKey(key: String): SagaDef? = all.firstOrNull { it.key == key }
}
