// Kiln name + logo review: config + candidates. Drawing helpers in kit.js; styles in css/candidates.css.
// Name checks (web searches, 2026-12-22) are first looks, not trademark searches.
// Fresh batch: the owner asked to drop fire and stone names ("Why are we so obsessed with stones? Go other
// directions"), so every name comes from a different place and every mark has its own visual style.
(() => {
  const lin = (u, id, a, b, x2 = "0", y2 = "1") => `<linearGradient id="${u}${id}" x1="0" y1="0" x2="${x2}" y2="${y2}"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient>`;
  const bgFill = (u, defs, id) => `<defs>${defs}</defs><rect width="1024" height="1024" fill="url(#${u}${id})"/>`;
  const solid = (c) => () => `<rect width="1024" height="1024" fill="${c}"/>`;
  const nameFacts = (family, meaning, say, clashes, effort = "M") => ({ Kind: family, Meaning: meaning, Say: say, Clashes: clashes, Effort: effort });

  const C = [
    {
      id: "now", n: 0, name: "Kiln", baseline: true, font: "Inter", weight: 700,
      tagline: "Today: the placeholder kiln arch with an ember, orange on near-black",
      ink: "#E8743B", accent: "#E8743B", made: "Made by Kiln",
      bg: () => `<rect width="1024" height="1024" fill="#0E0F11"/>`,
      glyph: (ink) => `<g transform="scale(9.4815)"><path d="M34,76 L34,52 A20,20 0 0 1 74,52 L74,76 Z" fill="none" stroke="${ink}" stroke-width="5"/><path d="M54,72 C46,72 44,64 50,58 C50,63 53,64 54,60 C57,64 62,66 58,72 Z" fill="${ink}"/></g>`,
    },
    {
      id: "magpie", n: 1, name: "Magpie", font: "Bricolage Grotesque", weight: 800,
      tagline: "An animal: the clever bird that collects bits and pieces and builds with them",
      concept: "Magpies are among the cleverest animals there are: they collect what catches their eye and build with it. That's the phone: it picks up what you need and builds it into something. A character gives the brand a face, and a bird is friendly to say hello to (“Hey Magpie”). Flat and bold: a black and white bird with a blue-green sheen on its wing, carrying a small gold ring. The only clash found: a finance assistant inside one wealth platform.",
      moves: ["A flat magpie: black head and tail, white belly, blue-green wing", "A small gold ring in its beak: something it found for you", "Warm off-white ground, no gradients", "Heavy rounded wordmark"],
      palette: [["Ink", "#16181D"], ["Belly", "#FFFFFF"], ["Sheen", "#1F8A8A"], ["Gold", "#F2B544"]],
      facts: nameFacts("Animal", "A clever bird that collects and builds", "“Hey Magpie”: two clear syllables", "Magpie (finance assistant inside WealthFluent); no phone or general assistant"),
      ink: "#16181D", accent: "#1F8A8A", made: "Made by Magpie", bg: solid("#F4EFE6"),
      glyph: (ink, u, mono) => {
        const w = mono ? ink : "#FFFFFF", t = mono ? ink : "#1F8A8A", g = mono ? ink : "#F2B544";
        return `<path d="M640 410 L760 352 L700 448Z" fill="${ink}"/>
          <path d="M346 640 C330 540 390 440 500 420 C580 404 650 440 660 500 C670 580 610 660 520 680 Z" fill="${ink}"/>
          <path d="M520 680 L300 760 L330 712 L470 650Z" fill="${ink}"/>
          <circle cx="602" cy="420" r="76" fill="${ink}"/>
          <path d="M520 680 C600 660 650 600 652 540 C620 600 560 630 480 640 Z" fill="${mono ? "none" : w}" ${mono ? `stroke="${ink}"` : ""}/>
          <path d="M400 560 C440 500 520 480 580 500 C540 540 480 570 410 590Z" fill="${t}" opacity="${mono ? 0 : 1}"/>
          <circle cx="618" cy="404" r="13" fill="${mono ? "#00000000" : "#FFFFFF"}"/>
          <circle cx="772" cy="380" r="30" fill="none" stroke="${g}" stroke-width="14"/>`;
      },
    },
    {
      id: "hum", n: 2, name: "Hum", word: "hum", font: "Sora", weight: 400,
      tagline: "A sound: you hum, it hums along; and a busy place “hums” with work",
      concept: "Hum is the sound of a voice before words, and of something quietly at work. It fits a phone you talk to that gets on with things. Three letters, soft, easy in any accent. The look is the opposite of everything so far: calm and airy, one continuous white line on a soft dusk gradient, rising like a voice. The catch: an AI radio app and a business phone platform both use Hum.",
      moves: ["One continuous hand-drawn wave line in white, rising in the middle", "Soft dusk gradient: lavender to peach", "Light lower-case Sora wordmark", "No hard edges anywhere"],
      palette: [["Lavender", "#8E8CE8"], ["Rose", "#E89AB8"], ["Peach", "#FFC59A"], ["White", "#FFFFFF"]],
      facts: nameFacts("Sound", "A hum: a voice before words; the sound of work", "“Hey Hum”: short, but “hey hum” runs together", "Hum (AI radio app), BlueHive HUM (business AI phone platform)"),
      ink: "#FFFFFF", accent: "#8E7CE0", made: "Made by Hum",
      bg: (u) => bgFill(u, lin(u, "g", "#8E8CE8", "#FFC59A", "1", "1"), "g"),
      glyph: (ink, u, mono) => `<path d="M300 540 C340 540 350 500 380 500 C410 500 410 580 440 580 C470 580 470 410 512 410 C554 410 554 640 590 640 C620 640 622 470 650 470 C680 470 684 540 724 540" fill="none" stroke="${mono ? ink : "#FFFFFF"}" stroke-width="40" stroke-linecap="round" stroke-linejoin="round"/>`,
    },
    {
      id: "mosaic", n: 3, name: "Mosaic", font: "DM Serif Display", weight: 400, track: "0",
      tagline: "Many small pieces making one picture: the phone is all the little things it made for you",
      concept: "A mosaic is one picture made of many small tiles, and the phone is many small things it made for you, set together into one home. Bold primary tiles on cream, a little Bauhaus, playful and colourful where everything before was dark and warm. A plain English word, easy to say. The only clash found is a contact-centre product called MosaicVoice.",
      moves: ["Five tiles of different sizes fitted into a square, one tilted as if just placed", "Bold red, yellow, blue and ink on cream", "Classic serif wordmark for contrast", "Each tile could become a plugin's colour"],
      palette: [["Cream", "#F6EFE2"], ["Red", "#E2483D"], ["Yellow", "#F5B82E"], ["Blue", "#2F5BD3"]],
      facts: nameFacts("Pieces", "One picture from many small tiles", "“Hey Mosaic”: three syllables", "MosaicVoice (contact-centre AI); Mosaic resource-management app"),
      ink: "#1B1C1E", accent: "#E2483D", made: "Made by Mosaic", bg: solid("#F6EFE2"),
      glyph: (ink, u, mono) => {
        const f = (c) => mono ? ink : c;
        return `<rect x="310" y="310" width="236" height="236" rx="30" fill="${f("#E2483D")}"/>
          <rect x="566" y="310" width="148" height="148" rx="30" fill="${f("#F5B82E")}"/>
          <rect x="566" y="478" width="148" height="236" rx="30" fill="${f("#2F5BD3")}"/>
          <rect x="310" y="566" width="148" height="148" rx="30" fill="${f("#1B1C1E")}"/>
          <rect x="478" y="566" width="68" height="68" rx="16" fill="${f("#F5B82E")}" transform="rotate(14 512 600)"/>`;
      },
    },
    {
      id: "bento", n: 4, name: "Bento", font: "Bricolage Grotesque", weight: 800,
      tagline: "A lunch box with a place for everything: your home screen, filled with what you need today",
      concept: "A bento is a box with a compartment for everything, packed for the day. Kiln's Home is the same: a few things made for you, each in its place. Friendly, a bit playful, and known all over the world. The look: a thick-outlined box seen from above, compartments in soft colours with a tiny shape in each. Clashes found: an AI calorie tracker and an old (2015) Android home-screen app.",
      moves: ["A bento box from above: thick dark outline, four compartments", "Soft pastel fillings, each with a tiny shape (a dot, a wave, a leaf)", "Sunny yellow ground", "Heavy rounded wordmark"],
      palette: [["Yellow", "#F7D774"], ["Ink", "#2A2522"], ["Mint", "#9FDCC4"], ["Salmon", "#F4A38C"]],
      facts: nameFacts("Everyday object", "A packed box with a place for everything", "“Hey Bento”: two clear syllables", "Bento AI calorie tracker; Bento (2015 Android home screen, gone)", "S"),
      ink: "#2A2522", accent: "#E07856", made: "Made by Bento", bg: solid("#F7D774"),
      glyph: (ink, u, mono) => {
        const f = (c) => mono ? "none" : c;
        return `<rect x="300" y="330" width="424" height="364" rx="56" fill="${f("#FFF8EC")}" stroke="${ink}" stroke-width="28"/>
          <path d="M520 330 V694 M300 520 H520 M520 470 H724" stroke="${ink}" stroke-width="24"/>
          <rect x="326" y="356" width="182" height="152" rx="34" fill="${f("#F4A38C")}"/><rect x="532" y="356" width="166" height="102" rx="30" fill="${f("#9FDCC4")}"/>
          <rect x="326" y="532" width="182" height="136" rx="30" fill="${f("#C9C3F2")}"/><rect x="532" y="482" width="166" height="186" rx="30" fill="${f("#FFE3A8")}"/>
          <circle cx="417" cy="432" r="30" fill="${ink}"/><path d="M370 604 q24 -30 48 0 t48 0" fill="none" stroke="${ink}" stroke-width="16" stroke-linecap="round"/>
          <path d="M615 380 c30 10 40 40 30 60 c-30 -10 -40 -40 -30 -60z" fill="${ink}"/><rect x="590" y="555" width="50" height="50" rx="12" fill="${ink}"/>`;
      },
    },
    {
      id: "origami", n: 5, name: "Origami", font: "Fraunces", weight: 500,
      tagline: "One sheet folded into whatever you need: the phone becomes the tool you ask for",
      concept: "Origami turns one plain sheet into anything: a bird, a boat, a box. That's the idea of a phone without apps: one surface folded into whatever you need right now, and unfolded after. Known everywhere, light and crafted. The mark is a paper bird in two tones of blue, folds shown as light and shade. The catch: it's long to say to a phone, and Meta's Origami Studio and an Origami AI chatbot builder use the name.",
      moves: ["A folded paper bird from flat triangles, two tones for light and shade", "Sky blue on white paper", "A soft serif wordmark", "The fold lines can animate (folding into the thing you asked for)"],
      palette: [["Paper", "#F8F7F2"], ["Sky", "#4C8DF0"], ["Shade", "#2C5FC0"], ["Light", "#A9C8F8"]],
      facts: nameFacts("Craft", "Folding one sheet into anything", "“Hey Origami”: four syllables, long", "Origami Studio (Meta's design tool), Origami AI (chatbot builder)"),
      ink: "#2C5FC0", accent: "#3A78E0", made: "Made by Origami", bg: solid("#F8F7F2"),
      glyph: (ink, u, mono) => {
        const a = mono ? ink : "#4C8DF0", b = mono ? ink : "#2C5FC0", c = mono ? ink : "#A9C8F8";
        return `<path d="M300 560 L512 480 L470 640Z" fill="${b}"/><path d="M512 480 L724 330 L600 560Z" fill="${a}"/>
          <path d="M512 480 L600 560 L470 640Z" fill="${c}"/><path d="M470 640 L600 560 L560 700Z" fill="${b}"/>
          <path d="M300 560 L350 440 L410 530Z" fill="${a}"/>
          ${mono ? "" : `<path d="M300 560 L512 480 L724 330 M512 480 L470 640 M512 480 L600 560" stroke="#F8F7F2" stroke-width="5" fill="none" opacity=".7"/>`}`;
      },
    },
    {
      id: "ferry", n: 6, name: "Ferry", font: "Instrument Serif", weight: 400, track: "0",
      tagline: "Something that carries you across: from what you said to what's done",
      concept: "A ferry takes you from one side to the other, back and forth, all day, without fuss. The phone does the same: from what you asked to what's done. It's a dependable, unglamorous word, which is its charm. The look is a retro travel badge: a little boat on waves in a navy circle with a sun. The searches found only ferry companies, no assistant called Ferry. The catch: some will hear “fairy”.",
      moves: ["A round navy badge: a small ferry on two waves, a yellow sun", "Retro travel-poster feel, cream and navy", "Serif wordmark", "“Hey Ferry”, “Made by Ferry”"],
      palette: [["Navy", "#1D2D50"], ["Cream", "#F6EEDC"], ["Sun", "#F5B82E"], ["Sea", "#4C8DB8"]],
      facts: nameFacts("Journey", "A boat that carries you across", "“Hey Ferry”: may be heard as “fairy”", "Only ferry companies and booking tools; no assistant"),
      ink: "#1D2D50", accent: "#2F6FA8", made: "Made by Ferry", bg: solid("#F6EEDC"),
      glyph: (ink, u, mono) => {
        const f = (c) => mono ? ink : c;
        return `<circle cx="512" cy="512" r="232" fill="${mono ? "none" : "#1D2D50"}" stroke="${mono ? ink : "none"}" stroke-width="26"/>
          <circle cx="600" cy="420" r="52" fill="${f("#F5B82E")}"/>
          <path d="M392 560 H632 L600 610 H420Z" fill="${f("#F6EEDC")}"/><rect x="440" y="500" width="120" height="56" rx="10" fill="${f("#F6EEDC")}"/><rect x="470" y="460" width="22" height="44" fill="${f("#F6EEDC")}"/>
          <path d="M330 640 q45 -26 90 0 t90 0 t90 0 t90 0" fill="none" stroke="${f("#4C8DB8")}" stroke-width="20" stroke-linecap="round"/>
          <path d="M360 690 q38 -22 76 0 t76 0 t76 0 t76 0" fill="none" stroke="${f("#4C8DB8")}" stroke-width="16" stroke-linecap="round" opacity=".7"/>`;
      },
    },
    {
      id: "kettle", n: 7, name: "Kettle", font: "Fraunces", weight: 600,
      tagline: "The most homely thing there is: ask, and it's on; a minute later, it's ready",
      concept: "“Put the kettle on” is how a lot of good things start. A kettle is homely, always there, and gives you what you want in a minute: like asking the phone for a tea timer and having it. Warm and a little funny as a name for a phone. The look: a round mint kettle with a curl of steam on cream, a friendly illustration. One clash: a family assistant you text, also called Kettle.",
      moves: ["A round flat kettle in mint with a dark handle", "A curl of steam rising from the spout", "Cream ground; warm serif wordmark", "The steam can move while it works"],
      palette: [["Cream", "#F7F0E3"], ["Mint", "#7CCFB0"], ["Ink", "#2A2E2C"], ["Steam", "#BFE8D8"]],
      facts: nameFacts("Home", "The kettle: put it on and it's ready in a minute", "“Hey Kettle”: two syllables, friendly", "Kettle (family AI assistant over iMessage)"),
      ink: "#2A2E2C", accent: "#3FA383", made: "Made by Kettle", bg: solid("#F7F0E3"),
      glyph: (ink, u, mono) => {
        const f = (c) => mono ? ink : c;
        return `<path d="M380 470 C390 430 440 410 512 410 C584 410 634 430 644 470 L670 690 C672 704 662 712 650 712 H374 C362 712 352 704 354 690Z" fill="${f("#7CCFB0")}"/>
          <path d="M440 410 C440 340 584 340 584 410" fill="none" stroke="${ink}" stroke-width="26" stroke-linecap="round"/>
          <path d="M644 500 L716 452 L726 470 L664 560Z" fill="${f("#7CCFB0")}"/>
          <rect x="482" y="386" width="60" height="28" rx="10" fill="${ink}"/>
          <path d="M370 712 H654" stroke="${ink}" stroke-width="22" stroke-linecap="round"/>
          <path d="M724 430 C700 400 740 380 716 350 C696 326 726 306 712 288" fill="none" stroke="${mono ? ink : "#9AD9C2"}" stroke-width="20" stroke-linecap="round"/>`;
      },
    },
  ];

  // ── Round 2: owner: "Redesign the logo for origami". Seven new Origami marks, each a different idea.
  const oriFacts = (idea, effort = "M") => ({ Kind: "Craft", Mark: idea, Say: "“Hey Origami”: four syllables", Clashes: "Origami Studio (Meta's design tool), Origami AI (chatbot builder)", Effort: effort });
  const ORI = (o) => Object.assign({ round: 2, name: "Origami", font: "Fraunces", weight: 500, made: "Made by Origami" }, o);
  const R2 = [
    ORI({
      id: "ori-corner", n: 8, tagline: "A plain sheet with one corner folded over: the very first fold, something about to be made",
      concept: "The simplest possible origami: a white sheet with its corner folded down, showing the coloured back. It's the moment before something is made, which is exactly the phone waiting for your ask. Instantly readable at 16 px, calm, and it doesn't try to be a specific animal or object. The catch: a sheet with a turned corner is also the usual “document” icon, so it may read as a files app.",
      moves: ["A white rounded sheet, top-right corner folded down", "The fold shows the sheet's teal back", "Teal ground", "Fraunces wordmark"],
      palette: [["Teal", "#138A8A"], ["Back", "#5CC2B8"], ["Paper", "#FFFFFF"], ["Shade", "#E3E8E6"]],
      facts: oriFacts("One sheet, one folded corner", "S"),
      ink: "#138A8A", accent: "#138A8A", bg: solid("#138A8A"),
      glyph: (ink, u, mono) => `<path d="M330 330 H580 L694 444 V660 A34 34 0 0 1 660 694 H364 A34 34 0 0 1 330 660 V364 A34 34 0 0 1 364 330Z" fill="${mono ? ink : "#FFFFFF"}"/>
        <path d="M580 330 L580 444 L694 444Z" fill="${mono ? "#00000055" : "#5CC2B8"}"/>${mono ? "" : `<path d="M580 444 L694 444 L700 452 L586 452Z" fill="#0E6E6E" opacity=".25"/>`}`,
    }),
    ORI({
      id: "ori-crane", n: 9, tagline: "The paper crane, redrawn: fewer, bolder folds in three tones of vermilion",
      concept: "Keeps the bird from today's Origami but makes it the classic paper crane, the symbol of origami, with only six folds so it holds up small. Vermilion on cream, a warmer and more confident colour than the blue. Recognisable at once, and the crane traditionally means luck and long life.",
      moves: ["A crane from six flat folds: wings raised, long neck, pointed tail", "Three tones of vermilion for light and shade", "Cream ground", "Fraunces wordmark"],
      palette: [["Cream", "#F7F0E3"], ["Vermilion", "#E2483D"], ["Light", "#F28A78"], ["Shade", "#A82E25"]],
      facts: oriFacts("A six-fold paper crane"),
      ink: "#C93A30", accent: "#E2483D", bg: solid("#F7F0E3"),
      glyph: (ink, u, mono) => {
        const L = mono ? ink : "#F28A78", M = mono ? ink : "#E2483D", D = mono ? ink : "#A82E25";
        return `<path d="M512 520 L404 300 L470 540Z" fill="${M}"/><path d="M512 520 L676 286 L566 548Z" fill="${L}"/>
          <path d="M410 576 L512 520 L614 576 L512 628Z" fill="${D}"/>
          <path d="M410 576 L318 404 L446 562Z" fill="${M}"/><path d="M318 404 L290 446 L332 430Z" fill="${D}"/>
          <path d="M614 576 L744 494 L602 590Z" fill="${L}"/>`;
      },
    }),
    ORI({
      id: "ori-ring", n: 10, font: "Sora", weight: 500, word: "origami",
      tagline: "An O folded from one paper strip: eight creases, light and shade alternating",
      concept: "The first letter of the name, made the way origami makes things: one strip of paper folded at eight corners into a ring, each face catching light differently. It's a logo and a letter at once, works as a status ring that can spin while it works, and sits well next to the lower-case wordmark.",
      moves: ["An octagonal ring folded from one strip", "Faces alternate indigo and periwinkle", "Cream ground", "Lower-case Sora wordmark"],
      palette: [["Cream", "#F6F1E7"], ["Indigo", "#2C3E91"], ["Periwinkle", "#6B82E0"], ["Ink", "#1B1C1E"]],
      facts: oriFacts("An O folded from one strip"),
      ink: "#2C3E91", accent: "#3F55C0", bg: solid("#F6F1E7"),
      glyph: (ink, u, mono) => {
        const pt = (R, k) => { const a = (k / 8) * Math.PI * 2 + Math.PI / 8; return [Math.round(512 + R * Math.cos(a)), Math.round(512 + R * Math.sin(a))]; };
        return Array.from({ length: 8 }, (_, k) => `<path d="M${pt(230, k)} L${pt(230, k + 1)} L${pt(136, k + 1)} L${pt(136, k)}Z" fill="${mono ? ink : k % 2 ? "#2C3E91" : "#6B82E0"}" ${mono ? `stroke="#00000033" stroke-width="6"` : ""}/>`).join("");
      },
    }),
    ORI({
      id: "ori-boat", n: 11, tagline: "The folded paper boat everyone made as a child: simple, cheerful, unmistakably paper",
      concept: "The paper boat is the origami almost everyone has folded. It says “made by hand, from one sheet” at a glance and feels friendly and nostalgic rather than technical. Coral and white on pale sky, it's the lightest, happiest of these.",
      moves: ["A classic paper boat: two hull folds and a centre sail", "Two tones of coral, one white face", "Pale sky ground", "Fraunces wordmark"],
      palette: [["Sky", "#DCEBF7"], ["Coral", "#F2735A"], ["Deep", "#C9503B"], ["Paper", "#FFFFFF"]],
      facts: oriFacts("A paper boat", "S"),
      ink: "#C9503B", accent: "#F2735A", bg: solid("#DCEBF7"),
      glyph: (ink, u, mono) => {
        const A = mono ? ink : "#F2735A", B = mono ? ink : "#C9503B", W = mono ? ink : "#FFFFFF";
        return `<path d="M512 316 L512 566 L404 566Z" fill="${W}"/><path d="M512 316 L620 566 L512 566Z" fill="${A}"/>
          <path d="M296 566 H512 L512 690 H392Z" fill="${B}"/><path d="M512 566 H728 L632 690 H512Z" fill="${A}"/>
          ${mono ? "" : `<path d="M296 566 H728" stroke="#FFFFFF" stroke-width="6" opacity=".6"/>`}`;
      },
    }),
    ORI({
      id: "ori-pinwheel", n: 12, font: "Bricolage Grotesque", weight: 700,
      tagline: "A folded pinwheel: four blades from one sheet, made to turn while it works",
      concept: "A paper pinwheel is folded from one square and spins in the wind. As a mark it's balanced and lively, and it has motion built in: it can turn while the phone is listening or making something. One colour in two tones keeps it from looking like a multi-colour tech logo.",
      moves: ["Four folded blades around a centre pin", "Each blade in two tones of violet, showing the fold", "White ground", "Bricolage wordmark"],
      palette: [["White", "#FBFAFE"], ["Violet", "#6A4BD8"], ["Lilac", "#A894F2"], ["Pin", "#2A1F5C"]],
      facts: oriFacts("A four-blade paper pinwheel"),
      ink: "#5A3EC8", accent: "#6A4BD8", bg: solid("#FBFAFE"),
      glyph: (ink, u, mono) => [0, 90, 180, 270].map((r) => `<g transform="rotate(${r} 512 512)"><path d="M512 512 L512 296 L620 296Z" fill="${mono ? ink : "#A894F2"}"/><path d="M512 512 L620 296 L716 296Z" fill="${mono ? ink : "#6A4BD8"}" ${mono ? 'opacity=".7"' : ""}/></g>`).join("")
        + `<circle cx="512" cy="512" r="22" fill="${mono ? "#00000055" : "#2A1F5C"}"/>`,
    }),
    ORI({
      id: "ori-bubble", n: 13, font: "Bricolage Grotesque", weight: 700,
      tagline: "A speech bubble folded from paper: you say it, and it's folded into being",
      concept: "Joins the name to how you use the phone: a speech bubble made of paper, its crease running corner to corner and its tail folded under. You talk; it folds what you said into a thing. Cream paper on deep navy gives it the most contrast of the set and a calm, night-time feel.",
      moves: ["A paper speech bubble with a diagonal crease", "The tail is a separate folded flap", "Cream paper tones on deep navy", "Bricolage wordmark"],
      palette: [["Navy", "#14213D"], ["Paper", "#F8F4EA"], ["Crease", "#DCD3BF"], ["Flap", "#BFB39A"]],
      facts: oriFacts("A folded paper speech bubble"),
      ink: "#14213D", accent: "#3A5BA0", bg: solid("#14213D"),
      glyph: (ink, u, mono) => `<path d="M350 316 H674 A40 40 0 0 1 714 356 V584 A40 40 0 0 1 674 624 H350 A40 40 0 0 1 310 584 V356 A40 40 0 0 1 350 316Z" fill="${mono ? ink : "#F8F4EA"}"/>
        ${mono ? "" : `<path d="M714 356 V584 A40 40 0 0 1 674 624 H350 A40 40 0 0 1 310 584 L714 330Z" fill="#DCD3BF"/>`}
        <path d="M384 624 H480 L370 726Z" fill="${mono ? ink : "#BFB39A"}"/>`,
    }),
    ORI({
      id: "ori-star", n: 14, font: "Sora", weight: 600,
      tagline: "Six folded points around a centre, like a folded paper flower: many parts, one shape",
      concept: "Six triangles folded around a hexagon, alternating light and shade, like a paper flower or a folded star. It reads as “many pieces making one whole”, which is how the phone's little made-for-you things fit together. Gold on ink: the most premium-looking of the set.",
      moves: ["Six folded triangles around a small hexagon", "Alternating gold and amber faces", "Ink ground", "Sora wordmark"],
      palette: [["Ink", "#16181D"], ["Gold", "#F5C04A"], ["Amber", "#D98A1E"], ["Centre", "#FFF1C9"]],
      facts: oriFacts("A six-point folded flower"),
      ink: "#D98A1E", accent: "#E8A23A", bg: solid("#16181D"),
      glyph: (ink, u, mono) => {
        const p = (R, k) => { const a = (k / 6) * Math.PI * 2 - Math.PI / 2; return [Math.round(512 + R * Math.cos(a)), Math.round(512 + R * Math.sin(a))]; };
        const petals = Array.from({ length: 6 }, (_, k) => `<path d="M${p(70, k)} L${p(232, k + 0.5)} L${p(70, k + 1)}Z" fill="${mono ? ink : k % 2 ? "#D98A1E" : "#F5C04A"}"/>`).join("");
        return petals + `<path d="M${Array.from({ length: 6 }, (_, k) => p(70, k)).join(" L")}Z" fill="${mono ? ink : "#FFF1C9"}"/>`;
      },
    }),
  ];
  R2.forEach((c) => { c.markFull = true; });
  // put the Origami redesigns first, right after today's icon and the round-1 Origami they replace
  const oi = C.findIndex((c) => c.id === "origami");
  const [ori] = C.splice(oi, 1);
  C.splice(1, 0, ori, ...R2);

  for (const c of C) {
    c.markFull = !c.baseline;
    c.render = (o) => KIT.card(c, o);
    c.views = KIT.views(c);
    if (c.baseline) {
      c.concept = "Today's launcher icon (res/drawable/ic_launcher_foreground.xml): a kiln's arch outlined in ember with a small flame inside, on #0E0F11. A placeholder from the first build.";
      c.facts = { Meaning: "An oven that fires clay", Clashes: "Kiln AI (AI evals and fine-tuning app)" };
    }
  }

  window.REVIEW = {
    key: "2026-12-22-kiln-name-v3",
    dir: "reports/2026-12-22-kiln-name",
    repo: "tianhaoz95/hejitech-apps",
    port: 8848,
    project: "projects/kiln",
    context: [
      "projects/kiln/CLAUDE.md",
      "projects/kiln/docs/decisions.md (#1: the name)",
      "projects/kiln/apps/android/app/src/main/res/drawable/ic_launcher_foreground.xml + mipmap-anydpi/ic_launcher.xml (adaptive icon, monochrome layer) + values/colors.xml (kiln_bg)",
      "projects/kiln/apps/android/app/src/main/kotlin/com/hejitech/kiln/ui/HomeScreen.kt (“Made by Kiln”, the ask bar's words)",
      "projects/kiln/aosp/device/heji/kiln/ (the system image: boot animation, product name)",
    ],
    brief: "Kiln is an agent-native phone OS: no apps, you talk to an agent that builds plugins on the fly; phase 1 is an Android launcher app, phase 2 an AOSP system image. It has on-phone voice input, so the name will be spoken (\"Hey ___\"). The owner is choosing a new name and logo. Rejected so far: fire names (Kiln variants, Ember and its marks, Brasa, Vesta, Pyra, Ardo, Vela, Hearth), stone and gem names (Garnet, Amber, Spinel, Facet, Shard, Rune) and others (Ilo, Mote, Wright, Onda, Fettle, Bisque, Sayso, Familiar, Atelier, Orra). Owner: \"Why are we so obsessed with stones? Go other directions\". This batch: one name from each of seven different places (an animal, a sound, pieces, an everyday object, a craft, a journey, home), each drawn in its own visual style. Dropped after searching: Lark (ByteDance's Lark Suite), Pocket, Parley, Sous, Tilly, Otis (crowded with AI apps), Plain (plain.phone), Conjure (an AI app builder). Name checks are quick web searches on 2026-12-22, not trademark searches. Round 2: owner: \"Redesign the logo for origami\". 08-14 are Origami marks: a folded corner, a six-fold crane, an O folded from a strip, a paper boat, a pinwheel, a paper speech bubble, a six-point folded flower.",
    title: "Kiln name and logo",
    subtitle: "Round 2: Origami logo redesigns",
    heading: "Origami: which logo?",
    intro: "<b>Round 2.</b> You asked for a new Origami logo: 08–14 (marked New) are seven different ideas, right after round 1's paper bird (05), each in its own colour. The other names from round 1 are further down. No fire, no stones. Seven names from seven different places (an animal, a sound, pieces, an everyday object, a craft, a journey, home), and each drawn in its own style, so you can react to the name and the look separately. Today's icon is first for scale. Open a card to see the icon in every launcher shape, from 192 px down to 16 px, on a stock phone, as the boot screen, inside Kiln's Home and as the status light. <b>Clashes</b> are quick searches, not trademark checks. Heart, note, crown a winner, then <b>Copy summary</b>.",
    legend: ["<b>7</b> new Origami logos", "<b>7</b> names", "Name checks: web, 2026-12-22", "Dropped after searching: Lark, Pocket, Parley, Sous, Tilly, Otis, Plain, Conjure"],
    round: 2,
    frame: "card",
    size: [400, 400],
    candidates: C,
  };
})();
