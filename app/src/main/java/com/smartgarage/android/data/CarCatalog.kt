package com.smartgarage.android.data

/**
 * Bundled make/model list for the "Select your car" steps, which run before sign-in and offline.
 * It only names the car on this phone; whether a car can connect is decided later by Smartcar.
 */
object CarCatalog {
    val popular = listOf("BMW", "Ford", "Honda", "Hyundai", "Kia", "Toyota")

    private val models: Map<String, List<String>> = mapOf(
        "Acura" to "ILX, Integra, MDX, RDX, TLX, ZDX",
        "Alfa Romeo" to "Giulia, Giulietta, Stelvio, Tonale",
        "Audi" to "A1, A3, A4, A5, A6, A7, A8, e-tron, e-tron GT, Q2, Q3, Q4 e-tron, Q5, Q7, Q8, TT",
        "BMW" to "1 Series, 2 Series, 3 Series, 4 Series, 5 Series, 7 Series, i3, i4, i5, i7, iX, X1, X2, X3, X4, X5, X6, X7, Z4",
        "BYD" to "Atto 2, Atto 3, Dolphin, Han, Seal, Sealion 7, Shark 6, Tang",
        "Buick" to "Enclave, Encore, Encore GX, Envision, Envista",
        "Cadillac" to "CT4, CT5, Escalade, Lyriq, XT4, XT5, XT6",
        "Changan" to "Alsvin, CS35 Plus, CS75, Karvaan, Oshan X7",
        "Chevrolet" to "Blazer, Bolt EV, Bolt EUV, Camaro, Colorado, Corvette, Equinox, Malibu, Silverado, Suburban, Tahoe, Trailblazer, Traverse, Trax",
        "Chrysler" to "300, Pacifica, Voyager",
        "Citroen" to "C3, C3 Aircross, C4, C5 Aircross, C5 X, e-C4",
        "Cupra" to "Ateca, Born, Formentor, Leon, Tavascan",
        "Dacia" to "Duster, Jogger, Logan, Sandero, Spring",
        "Dodge" to "Challenger, Charger, Durango, Hornet",
        "Fiat" to "500, 500e, 500X, Panda, Tipo",
        "Ford" to "Bronco, Bronco Sport, Edge, Escape, Expedition, Explorer, F-150, F-150 Lightning, Fiesta, Focus, Kuga, Maverick, Mustang, Mustang Mach-E, Puma, Ranger",
        "GMC" to "Acadia, Canyon, Hummer EV, Sierra, Terrain, Yukon",
        "Genesis" to "G70, G80, G90, GV60, GV70, GV80",
        "Haval" to "H6, H6 HEV, H9, Jolion, Jolion HEV",
        "Honda" to "Accord, BR-V, City, Civic, CR-V, Fit, HR-V, Jazz, Odyssey, Passport, Pilot, Prologue, Ridgeline, Vezel",
        "Hyundai" to "Accent, Elantra, i10, i20, i30, Ioniq, Ioniq 5, Ioniq 6, Kona, Kona Electric, Palisade, Santa Cruz, Santa Fe, Sonata, Tucson, Venue",
        "Infiniti" to "Q50, Q60, QX50, QX55, QX60, QX80",
        "Jaguar" to "E-Pace, F-Pace, F-Type, I-Pace, XE, XF",
        "Jeep" to "Avenger, Cherokee, Compass, Gladiator, Grand Cherokee, Renegade, Wagoneer, Wrangler",
        "Kia" to "Carnival, Ceed, EV3, EV6, EV9, Forte, K5, Niro, Picanto, Rio, Seltos, Sorento, Soul, Sportage, Stonic, Telluride",
        "Land Rover" to "Defender, Discovery, Discovery Sport, Range Rover, Range Rover Evoque, Range Rover Sport, Range Rover Velar",
        "Lexus" to "ES, GX, IS, LS, LX, NX, RX, RZ, TX, UX",
        "Lincoln" to "Aviator, Corsair, Nautilus, Navigator",
        "MG" to "4 EV, 5 EV, Cyberster, HS, ZS, ZS EV",
        "Mazda" to "CX-3, CX-30, CX-5, CX-50, CX-60, CX-90, Mazda2, Mazda3, Mazda6, MX-5",
        "Mercedes-Benz" to "A-Class, B-Class, C-Class, CLA, E-Class, EQA, EQB, EQE, EQS, G-Class, GLA, GLB, GLC, GLE, GLS, S-Class",
        "Mini" to "Clubman, Convertible, Cooper, Cooper Electric, Countryman",
        "Mitsubishi" to "Eclipse Cross, Lancer, Mirage, Outlander, Outlander PHEV, Pajero",
        "Nissan" to "Altima, Ariya, Frontier, Juke, Kicks, Leaf, Maxima, Murano, Pathfinder, Qashqai, Rogue, Sentra, Versa, X-Trail",
        "Opel" to "Astra, Corsa, Crossland, Grandland, Mokka",
        "Peugeot" to "208, 2008, 308, 3008, 408, 508, 5008, e-208, e-2008",
        "Polestar" to "2, 3, 4",
        "Porsche" to "718, 911, Cayenne, Macan, Panamera, Taycan",
        "Ram" to "1500, 2500, 3500, ProMaster",
        "Renault" to "Austral, Captur, Clio, Kadjar, Megane, Megane E-Tech, Zoe",
        "Rivian" to "R1S, R1T",
        "Seat" to "Arona, Ateca, Ibiza, Leon, Tarraco",
        "Skoda" to "Elroq, Enyaq, Fabia, Kamiq, Karoq, Kodiaq, Octavia, Scala, Superb",
        "Subaru" to "Ascent, BRZ, Crosstrek, Forester, Impreza, Legacy, Outback, Solterra, WRX",
        "Suzuki" to "Alto, Bolan, Cultus, Every, Jimny, S-Cross, Swift, Vitara, Wagon R",
        "Tesla" to "Cybertruck, Model 3, Model S, Model X, Model Y",
        "Toyota" to "4Runner, Aqua, Avalon, bZ4X, C-HR, Camry, Corolla, Corolla Cross, Fortuner, GR86, Highlander, Hilux, Land Cruiser, Prado, Prius, RAV4, Sequoia, Sienna, Supra, Tacoma, Tundra, Venza, Vitz, Yaris",
        "Volkswagen" to "Arteon, Atlas, Golf, ID.3, ID.4, ID.5, ID.7, ID. Buzz, Jetta, Passat, Polo, T-Cross, T-Roc, Taos, Tiguan, Touareg",
        "Volvo" to "C40, EX30, EX90, S60, S90, V60, V90, XC40, XC60, XC90",
    ).mapValues { (_, v) -> v.split(", ") }

    val makes: List<String> = models.keys.sortedBy { it.lowercase() }

    fun models(make: String): List<String> = models[make].orEmpty()
}
