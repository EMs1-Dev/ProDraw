# Changelog

What's new in every version of ProDraw. The section of the published version becomes the text of the GitHub release.

## 0.22 - 2027-01-02

### Added
- **Pills you arrange yourself**: drag commands from one pill to another, take out the ones you don't need, and add new ones, such as “New layer”, “Flip canvas” or your favorite brushes. Each pill can sit on any edge or corner of the screen, and the size and opacity sliders work lying down too. To start, hold the Actions button or open Actions › Preferences › Arrange the pills. Everything can also be done by tapping, without dragging.
- **Layouts**: keep more than one arrangement, for example for sketching, inking and painting. Each can start from a ready-made one or from a copy, and remembers wide and narrow screens separately. The “Next layout” command switches between them from a gesture, the quick menu, a pill or the keyboard (D).

### Changed
- Panels open on the side of the pill that calls them.
- Several commands have an icon of their own instead of sharing one.

## 0.21 - 2027-01-01

### Added
- **Brush eyedropper**: every stroke now remembers how it was made. Hold one, or tap it with the eyedropper, to pick up its brush, size, opacity and color. Choose “Brush” in the eyedropper bar to always work this way, or give the “Brush eyedropper” command to a gesture or a key (Shift+I). It follows strokes when you move, merge, copy or crop them, and brings back brushes you have deleted. It only works on strokes made from this version on.
- **Drawing versions**, in Actions › Canvas: set a moment aside, such as “before color”, and carry on. Later you can compare it with the current drawing by moving a slider, go back to it, or open it as a separate drawing. Going back keeps what you had among the versions and can be undone. Layers that haven't changed take no extra space.

If you sync several devices, update them all: when an older version saves a drawing, it drops its versions and the record of the brushes.

## 0.20 - 2026-12-31

### Added
- **Text**: letter weight (the ones each font really has, including variable font files), all caps, space between two letters and height of single letters on the line. Put the cursor between two letters, or select some, to adjust them.
- **Glitch** has four new modes besides the bands: artifacts, wave, signal and divergence, each with its own controls.
- **Halftone** over the colors of the artwork, and a **burn** control in Bloom that makes the lights blaze.
- **Shade** blend mode: it lowers the light to that of the layer without changing the hue underneath. Other apps read it as Darken.
- **New canvas in centimeters, millimeters or inches**: changing the DPI then keeps the size of the paper.
- **Time-lapse quality for each drawing**, chosen when creating the canvas or from Actions › Video.
- **Paint through** on 3D models with several parts: the brush reaches the chosen part even where another one covers it, and the covered part shows through.
- **Rotated thumbnails** in the gallery, with two fingers or from the menu of the drawing. The drawing itself doesn't change.
- **GIF**: a single palette for all frames, and the opacity below which a pixel becomes transparent.

## 0.19 - 2026-12-31

### Added
- **English**: the whole app now speaks English as well as Italian. It follows the language of the device, with English for every other language, or you can choose one in Preferences and on the welcome screen.
- **Cloud** with Nextcloud or any WebDAV server: keep a backup of your drawings, or the same drawings on all your devices. It works on its own when you close a drawing and when you open or leave the app, only on unmetered networks if you like. If a drawing changes in two places both versions are kept, and deleted ones can be recovered for 30 days. It starts from Settings › Cloud.
- **Two fingers in Transform** move, scale and rotate the drawing instead of the canvas. It is on by default, and can be turned off from the bar or in Preferences.
- **Quick preview in the gallery**: hold the pen over a drawing, or a stack, to see it larger. It also works with a mouse.

### Changed
- In Transform, the option that rotated only the box is now called **Tilted frame** and says what it is for: the frame tilts like the drawing inside it, so you can pull its sides without distorting it. One button tilts it on its own to hug the content.
- Opening a drawing and closing it without touching it no longer changes its date.
- The readme and this changelog are now in English.

### Fixed
- Undoing with two fingers works as soon as you lift the pen, without waiting. The palm still leaves no marks.

## 0.18 - 2026-12-30

### Added
- **Tip turned at random on each stroke**: every stroke starts at a different angle and keeps it to the end. It is an alternative to random rotation, which changes with every stamp.
- **Follow the stroke, as much as you like**: the tip can turn only partly with the line, or the opposite way. Before it was just on or off.
- **Lighter only, darker only**: random brightness variation can be kept in one direction, per stamp or per stroke.
- **Attack driven by the pen**: in wet paint, how much color stays on the canvas can depend on tilt or pressure.
- **Separate grains for metal and roughness** on 3D models, each with its own scale.

### Changed
- Importing a `.brush` now reads the rotation per stroke, how much the tip follows the line, separate lighter and darker, and attack driven by tilt. Brushes you already imported stay as they are: import them again to get these.

### Fixed
- On 3D models, the first stroke with a material grain that had not been used yet could spread its pattern over the whole layer.

## 0.17 - 2026-12-30

### Added
- **Randomness follows the pen**: scatter, number of stamps, grain depth, random color and the other random values can depend on how hard you press, how light your hand is or how much you tilt the pen. Choose it with the button next to the slider, in the brush editor.
- **Gradual response for each pressure effect**: size can arrive slowly and opacity at once, or the other way round. It is below the curve of the effect; those without their own follow the shared one.
- **Start and end together**: the two ends of the stroke stay the same length, and moving one moves the other. This also applies to finger tapers.
- **Starting sizes per tool**: in the Properties tab you choose where the size and opacity sliders go when you pick up the brush, the smudge tool or the eraser.

### Changed
- Importing a `.brush` now also reads the sizes for smudge and eraser, linked tapers and values driven by tilt. From `.abr` files it reads scatter, number of stamps and grain driven by pressure and tilt, the random number of stamps, and the minimum and random grain depth. Brushes you already imported stay as they are: import them again to get these.

## 0.16 - 2026-12-29

### Added
- **Preview under the hovering pen**: inside the outline you see the tip with its shape, color and opacity, tilted and turned like the pen. Turn it on in Actions › Preferences, together with the outline.
- **Assumed pressure**: the outline is as wide as the stroke at the pressure you choose, instead of always at the maximum. It matters for brushes that change as you press.
- **Roundness and angle of the tip** can also be set by dragging its figure, in the Shape tab of the brush editor. The rotation pauses every 15 degrees.
- **Ready-made renderings**: light, medium or full glaze, layered, opaque, soft or strong blend. They set flow, glazing and wet paint together; the rest of the brush does not change.
- **A tilt angle for each effect**, color included, with the button next to the slider. Those without their own follow the shared one.
- **Unlinked tips** in dual brushes: the second one can have its own size in pixels, which the size slider does not change.

### Fixed
- The brush outline follows the shape of the tip: for flat ones it is no longer a circle.

## 0.15 - 2026-12-28

### Added
- **Tilted pen**: the angle from which it starts to count; gradation, which fades the stamp towards the edge like a pencil lead used on its side; and how much the grain grows as the stroke widens.
- **Search among tips and grains** in the brush editor: by name or by the brush that uses them, with a picture of each. It also finds those of imported brushes, to reuse in another one.
- **Layer blend modes between the two tips** of a dual brush, on top of the five combinations that were already there.
- **Brush preview**: minimum and maximum pressure, tilt, pen orientation, and whether to show wet paint. They only change the sample in the list, not the stroke.
- **Grain on 3D models**: it follows the view, as it did until now, or it lies on the surface and stays continuous from every side.
- **Separate mirrors**: the tip is mirrored at random horizontally, vertically or both ways.

### Changed
- Importing a `.brush` or `.abr` now tells the two mirrors apart. From `.brush` files it also reads gradation, grain growth, grain on models and the blend between the two tips; from `.abr` files the Darken, Overlay and Color Dodge blends between the two tips.
- In the brush editor every tab opens from the top, and while you type the test sheet makes room for what you are looking for.

## 0.14 - 2026-12-28

### Added
- **A pressure curve for each effect**: size, opacity, flow, grain filling, flattening, and the four color effects. Open it with the button next to the slider, in the brush editor; those without their own follow the shared one.
- **Filter for tip and grain**: smooth, as it was until now; sharp, which keeps more detail when the stamp is small; nearest, with no shading, for pixel brushes.
- **Colors of the test sheet**: automatic, the current color, the secondary one or one from the palette in front. Each stroke keeps its own, on the canvas background, so you can see how two tints overlap or mix.
- **Several palettes at once**: with Select you can reorder, delete, share or drag them into another app, in a single `.ase` file.

### Changed
- Importing a `.brush` keeps the pressure curves as they were drawn, effect by effect, and the filter chosen for tip and grain.

## 0.13 - 2026-12-27

### Added
- **Accessibility tab**, in the settings and in the Actions panel: it gathers the aids for seeing, touching and hearing. You can also reach it from the welcome screen.
- **One-finger controls**: a pill you can drag anywhere, with undo, redo, zoom, move and fit. With Zoom on, a finger moving away from the center brings the canvas closer, and circling around it rotates it. Meanwhile the finger does not paint; the pen does.
- **Screen reader**: buttons, sliders, colors, layers, brushes, frames and gallery drawings introduce themselves by name and tell their state. What you do by dragging or holding has a matching action: reordering layers, brushes and colors, adjusting curves, gradients and lights, moving and rotating a transformation.
- **High contrast** for both the light and the dark theme. From Android 14 it also turns on by itself, when the system asks for it.
- **Larger text**: rows, tabs and sliders grow with the size chosen on the device. If it is very large, holding an icon shows its name in big letters.
- **Name of the color** in a message, when you pick it with the eyedropper or from a palette.
- **Confirmation sounds**: an action that worked, one that cannot be done, a recognized gesture.
- **Motion filter for all brushes**, with how much expression to keep, and **stroke start** from the average of the first points, for a tip that shakes as it lands.
- **Tolerant touch** in menus: the first point touched is what counts, and a finger that slips or a repeated tap does not trigger anything else.
- **Keyboard**: F6 goes from the canvas to the buttons and back; there Tab and the arrows move through the controls and adjust the sliders.
- **Move up and down** in the layer options, with one-finger controls on, and in the palette menu.

### Changed
- Screen readers now say the color components in full: Hue, Saturation, Brightness, Red, Green, Blue.

### Fixed
- Opening the color panel could freeze the interface for a moment: the disc is now computed much faster.

## 0.12 - 2026-12-27

### Added
- **Grain that slides under the tip**: choose how much the brush drags it along, from still paper to a smeared texture, and whether it starts from a different point at every stamp, at every stroke or never. It can also **grow with the size** of the brush.
- **Stroke end visible while drawing**, not only when lifting the pen. Turn it on for each brush, in the Taper tab.
- **Gradual pressure**: the stroke thickens little by little instead of following the hand at once.
- **Transparency threshold**: where the stroke covers enough it is solid, the rest disappears. It also applies to the eraser.
- **Mix by luminance**: colors join like lights, with no gray between two distant tints.
- **Opacity limits** and **smudge strength** for each brush.
- **Tip upright relative to the screen** even when the canvas is rotated, and **random width** of the stamps.
- **Preview with a single stamp**, and at the size you want, to recognize brushes that have a figure.
- **Two new brushes**: Pixel and Dragged charcoal.
- **Brushes and palettes to other apps**: dragged out of the panel, side by side or past the edge of the window, they become a `.probrush` or `.ase` file.
- **Transform, fill the canvas**: with snapping on, the Fit button covers the whole canvas instead of fitting inside it.
- **Transform in a single step**, from the settings: after confirming, Undo removes the whole transformation.

### Changed
- `.brush` files also bring opacity limits, the end visible while drawing and gradual pressure.

### Fixed
- In `.brush` files, grain that slides only partly became still or fully dragged: now it keeps the amount chosen by its author.

## 0.11 - 2026-12-27

### Added
- **Try brushes before saving them**: with the editor open you draw on the canvas with the brush you are adjusting, with its own size and opacity.
- **Test sheet** in the brush editor: strokes made there are redrawn at every adjustment and do not touch the drawing. It can be enlarged.
- **Previews for wet paint and smudge**: the stroke crosses some color already laid down, so you can see how it drags it.
- **Tip pressure**: at the ends of the stroke it is like pressing less and less, and everything the brush ties to pressure changes. It is there for fingers too, and is read from `.brush` files.
- **Reorder palettes** by dragging them, and duplicate them.
- **Move colors** within a palette or to another one, by holding them; from the same menu you can replace them with the current color, rename and remove them.
- **Palettes with names**: every color is a card with its name, given by ProDraw or chosen by you. Names are read from `.ase`, `.aco` and `.gpl` files and are kept in shared palettes.

### Changed
- Holding a color in a palette opens a menu, instead of removing it at once.

### Fixed
- Opening the colors or another panel while editing a brush lost the adjustments: now the editor is as you left it.

## 0.10 - 2026-12-27

### Added
- **Wet paint** with attack (how much color stays on the canvas), grade (how much the texture of the tip stands out), blur and random wetness. Blur melts the color already laid down; blur and grade also apply to the smudge tool.
- **Two new brushes**: Raw oil and Wet on wet.
- **Random spacing and number of stamps**, and spacing that changes with speed.
- **Grain depth** that can be random, with a minimum, and grain that fills in as you press or tilt the pen.
- **Pressure and tilt on flow**, taking into account how many stamps overlap: at half pressure the stroke covers half.
- **Motion filter**: removes jitters in the same way at every speed, and a slider lets part of them back.
- **Different tapers for the finger**, and a tip from thin to blunt.
- **Repeating textures** from a photo: the edges are blended or mirrored, the light is evened out and the preview shows the repetition.
- **Photo of the author** on brushes and drawings. It is also read from `.brushset` files.
- **Outline under the pen** chosen for each brush.
- `.brush` and `.brushset` files also bring finger tapers, the motion filter, blur and the other new settings.

### Fixed
- The tip of the stroke flickered while drawing with brushes that have random flow, random mirroring or grain that follows the tip.

## 0.9 - 2026-12-27

### Added
- **Reorder brushes** by dragging them, within their set or to another one. Sets and libraries can be reordered too.
- **Several brushes at once**: swipe right to select them, then move, copy, duplicate, share or delete them in one go.
- **Share whole libraries**: a single `.probrush` file holds sets, order and icons, and whoever opens it finds the library as it was. Files with several sets inside are split by themselves.
- **Icons for sets**, to choose from about thirty.
- **One layer alone**: hold the eye of a layer or group to see only that one, and hold it again to put everything back.
- **Fill threshold with the finger down**: pause on the canvas with a color in hand, it fills, and moving sideways adjusts the threshold.
- **One pixel at a time** in Transform, by tapping outside the box on the side you want to move it to. The bar also tells the position.
- **Transform steps** in the history even after you leave, one by one.
- **Undo in Liquify**, push by push, with the buttons or the usual gestures. It includes the slider and the reset.
- **Palette in sight** in all the color tabs, chosen with the pin.

### Fixed
- An interrupted gesture in Liquify left the push made up to that moment.
- On phones the color panel covered the canvas while dragging a color, and cut the edge of the disc.

## 0.8 - 2026-12-27

### Added
- **Transform by numbers**: width, height and angle can be typed, with linked or free proportions. Open it from the ruler or by tapping a handle.
- **Undo in Transform** one step at a time, with the buttons or the usual gestures, without leaving.
- **Box that rotates on its own** in Transform, to line it up with tilted content, and that can be straightened.
- **Warp**: when the mesh folds over you choose, point by point, whether that part is in front, in the middle or behind.
- **Pick a layer by touch**: a tap on the canvas chooses the layer at that point, with a list if there are several. It is also an action for gestures and the quick menu.
- **Eyedropper** on the whole image or on the active layer only. A second finger switches between the two.
- **Last selection** can be brought back, by holding Selection or from its bar.
- **Brush libraries**: create others besides ProDraw's own, and move or copy brushes and sets between them.
- **Brush trash**: deleted ones can be recovered for 30 days.
- **Recent**: pin brushes on top, remove them one by one or clear them all.
- **Same brush** on brush, smudge and eraser, by holding the tool's icon.
- **Drag colors** from the panel to the canvas to fill, from history, palettes and harmonies. The history can be cleared.
- **Liquify**: a slider reduces the whole deformation, and a button resets it.

### Fixed
- In Transform, a second finger landing during a drag left the box moved halfway.
- Opening and closing Transform without moving anything left an empty step to undo and removed the selection.

## 0.7 - 2026-12-27

### Added
- **Crop** with rotation from -45° to 45° and a rule-of-thirds grid, locked proportions (like the canvas, 1:1, 5:4, 4:3, 3:2, 16:9, A paper, or the current ones), swapping of width and height, and snapping to the edges and center of the canvas and its content. After a rotation “Remove empty corners” tightens the box just enough.
- **Brush size tied to the screen**, in Preferences: when you zoom in the stroke stays equally wide under the pen. With the whole canvas in view it is the same as ever.
- **Interface that disappears while you draw**, after a time you choose. It comes back shortly after the last stroke, or at once with a finger tap. The reference window stays.
- **Fingers under the hovering pen**: two fingers of the other hand change the size, by spreading, or the opacity, by sliding. It depends on the device: some do not sense fingers when the pen is near.
- **Adjustable delays** for holding and for automatic shapes.
- **Brush outline** in the chosen color and, if you like, visible while drawing too.

### Fixed
- In Crop, the Enter key cut even when you had chosen to resize the drawing.
- An invalid measure closed the crop and lost the box.

## 0.6 - 2026-12-27

### Added
- **Burnt edges** in brushes: along the edge of the stroke the color darkens, or lights up, with the blend mode you choose. New brush: “Burnt wash”.
- **Grain** of brushes with its own blend mode, an angle and, if it follows the tip, rotation with the stroke.
- **Roundness** of the tip driven by pressure and tilt, one way or the other, and random. Like burnt edges and grain, it is also read from `.brush` and `.brushset` files; from `.abr` files roundness and the Overlay blend of the grain are read.
- **Brush material**: on 3D models a brush can leave its own metal and roughness, with a separate grain. New brush: “Gold leaf”.
- **Brush author and signature**: name, creation date and signature, also read from imported brushes and written in `.probrush` files. A **restore point** keeps the brush as it is, to go back to after adjusting it.
- **PDF quality**: Good, Better or Maximum (lossless). In CMYK it is always lossless.
- **Dithering in GIFs** that can be turned on or off.
- **Detachable Color panel**: a window you can move, which stays open while you draw.
- **Continuous undo**: adjust the delay before it starts and its speed.
- **Snapping** in Transform only below a certain dragging speed.
- **Noise** that is additive, which only lightens, and the “Billows” shape.

### Fixed
- Undoing the first stroke with a material left an empty “Material” layer.
- In Noise, “Ridges” drew grooves: now it makes ridges, and the grooves are called “Billows”.

## 0.5 - 2026-12-26

### Added
- **Secondary color**: choose it in the Color panel, next to the main one, and swap the two with a tap.
- **Color that follows the pen**: by pressing or tilting, a brush can change hue, saturation and brightness, or move to the secondary color. The secondary can also come in at random, at every stamp or every stroke. Two new brushes to try it: “Two tones” and “Two-color pencil”. These settings are also read from `.brush`, `.brushset` and `.abr` files.
- **Transform** snaps to the edges and centers of the canvas and of the other layers, when moving and resizing, with lines showing the alignment. The distance is adjustable, and 15° steps for rotation are turned on separately.
- **Histogram** in Curves, of the three channels together or of one only.
- **Noise** in color, with adjustable octaves and turbulence.
- **Selection veil**: choose how much you see outside the selected part, from the selection bar or in Preferences.

### Fixed
- With brushes that change color at every stroke, the tip of the stroke could show another color for a moment.
- The selection outline was missing on some sides.

## 0.4 - 2026-12-26

### Added
- **Pressure curve** of the pen that can be shaped by points, with a small sheet to try it; the sensitivity slider remains for quick adjustments.
- **Several drawings at once**: from the gallery selection you can share or save them as PNG, JPEG, PSD, OpenRaster, TIFF and PDF, or in a single PDF. 3D models are exported as GLB.
- **Custom gradient map**: up to ten colors to move along the strip, with gradients you can save.
- **More quick menus**, up to twelve, each with a name; switch from the menu itself or with the “Next quick menu” action.
- **Assisted drawing per layer**: guides and symmetry turn on and off on each layer.
- **Palette from the camera**: a shot becomes a palette.
- **Liquify**: Distortion makes the push irregular, Momentum keeps it going after you lift the pen.
- **Warp** with a 3 × 3, 5 × 5 or 7 × 7 mesh.
- **Separate textures** of 3D models: for each part color, metal, roughness and, if present, relief and shadows.
- **HEVC** for videos and time-lapses, where the device allows it.

### Fixed
- The home screen settings and the what's new card popped up abruptly: now they have the same animation as the panels.
- In Warp the points of the mesh lie on the drawing, and moving one only moves the cells around it.
- In curves the handles at the corners were half hidden.
- The Back button during a long export closed the app: now it cancels the export.

## 0.3 - 2026-12-26

### Added
- **Gallery**: holding a drawing selects it, the menu stays in the three dots; full-screen preview with zoom; logo and version at the top left.
- **Open with and Share**: images, PSD, PDF, videos, 3D models, brushes and palettes arrive from other apps, in the open drawing or in a new one.
- **Photos** taken straight onto a layer.
- **Stored sizes** on the sidebar, for each brush, and **canvas formats** you can save with a name.
- **Text** underlined, outline only, vertical and justified.
- **Recolor**: a tap changes the color of one area or of all those with the same color.
- **Liquify**: new Crystals and Edge modes.
- **Export**: layers as separate PNGs, WebM video with a transparent background, adjustable quality for videos and for the time-lapse recording (up to 4K).
- **Signature** to insert on a layer and **author** written in the metadata of PNG, JPEG, TIFF and PDF.
- **External display**: the whole canvas, without menus, on a monitor or TV.
- **Widget** with the last drawing, to reopen it with a tap.

### Fixed
- The home screen settings also close when tapping outside the box.
- Typing text quickly on a large canvas left the drawing behind, and the field could go back to an old text.

## 0.2 - 2026-12-26

### Added
- **Page assistant** for comics and notebooks: each layer or group is a page, with one fixed page below or above all of them. It exports to a multi-page PDF (CMYK too) or an archive of PNGs, and imports PDFs.
- **Video in animation**: choose the clip, the frames per second and whether to put them in the open drawing or in a new one.
- **Animated 3D models**: glTF, GLB and USDZ animations (nodes, skeletons, shapes) play and can be paused to paint in a pose; still models move too, with turns and swings. Export to MP4, GIF or animated PNG.
- **3D lights and environments**: up to six lights with adjustable position, color and intensity, ready-made setups and eight environments.
- **A texture for each part** of a model, each with its own layers; parts can be hidden.
- **Drag between apps**: files to drop in the gallery or in a drawing; drawings, layers and formats to take out.
- USDZ models with several versions ask which one to open; relief and shadows of the materials are shown and exported again.
- A card with the news at the first start after an update, always available from the information page.

### Fixed
- USDZ models with MaterialX materials opened without colors.
- The settings icon looked like a sun: now it is a gear.
- Imported images are split into tiles much faster.

## 0.1 - 2026-12-26

First trial version.

### Added
- **Drawing**: 41 editable brushes, dual brushes, smudge, eraser, stabilization, automatic shapes you can adjust, pen pressure and tilt, and the palm leaves no marks.
- **Layers**: groups, masks, clipping, blend modes, private and locked layers, dragging between drawings.
- **Selections, transformations, editable text** and **adjustments**, also by brush: curves, blurs, liquify, clone and more.
- **Color**: disc, values, harmonies, palettes, sRGB, Display P3 and CMYK with ICC profiles, 8 or 16 bits per channel.
- **Animation and time-lapse**, exported as video, GIF or animated PNG.
- **3D models** (OBJ, glTF, GLB, USDZ): paint color, metal and roughness straight onto the surface, use selections, text and transformations, and look at them in your room in augmented reality.
- **Import** of `.brush`, `.brushset` and `.abr` brushes, palettes, fonts, PSD and OpenRaster.
- Customizable gestures, quick menu and keyboard shortcuts.
