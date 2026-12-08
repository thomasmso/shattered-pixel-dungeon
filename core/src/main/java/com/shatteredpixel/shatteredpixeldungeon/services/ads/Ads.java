/*
 * Pixel Dungeon
 * Copyright (C) 2012-2015 Oleg Dolya
 *
 * Shattered Pixel Dungeon
 * Copyright (C) 2014-2026 Evan Debenham
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>
 */

package com.shatteredpixel.shatteredpixeldungeon.services.ads;

import com.shatteredpixel.shatteredpixeldungeon.scenes.TitleScene;
import com.shatteredpixel.shatteredpixeldungeon.scenes.WelcomeScene;
import com.watabou.noosa.Game;
import com.watabou.noosa.Scene;

//when interstitials are shown; the platform's AdsService loads and shows them
public class Ads {

	public static AdsService service;

	public static boolean supportsAds(){
		return service != null;
	}

	//frequency cap for the between-floors interstitial
	private static final int FLOORS_PER_AD = 3;
	private static final long MIN_INTERVAL = 1000*60*3; //3 minutes, counting the launch ad

	private static int floorsSinceAd = 0;
	private static long lastShown = 0;
	private static boolean launchDecided = false;

	//the launch ad belongs to the title screens; once a run has started it would interrupt play
	public static boolean onLaunchScreen(){
		if (Game.instance == null) return true;
		Scene scene = Game.scene();
		return !Game.switchingScene()
				&& (scene == null || scene instanceof WelcomeScene || scene instanceof TitleScene);
	}

	//called by the platform whenever the interstitial has loaded. The first load is shown at
	// launch if the player is still on the title screens; otherwise it waits for a floor
	public static synchronized void adLoaded(){
		if (launchDecided || !supportsAds()) return;
		launchDecided = true;
		if (onLaunchScreen() && service.isReady()){
			show(AdsService.Placement.LAUNCH);
		}
	}

	//called after descending to a floor the hero has not been on before
	public static synchronized void newFloorReached(){
		if (!supportsAds()) return;
		floorsSinceAd++;
		if (floorsSinceAd < FLOORS_PER_AD) return;
		if (System.currentTimeMillis() - lastShown < MIN_INTERVAL) return;
		if (service.isReady()){
			show(AdsService.Placement.BETWEEN_FLOORS);
		}
	}

	private static void show(AdsService.Placement placement){
		floorsSinceAd = 0;
		lastShown = System.currentTimeMillis();
		service.show(placement);
	}

}
