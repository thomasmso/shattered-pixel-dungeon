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

package com.shatteredpixel.shatteredpixeldungeon.android;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.applovin.mediation.MaxAd;
import com.applovin.mediation.MaxAdListener;
import com.applovin.mediation.MaxError;
import com.applovin.mediation.ads.MaxInterstitialAd;
import com.applovin.sdk.AppLovinMediationProvider;
import com.applovin.sdk.AppLovinSdk;
import com.applovin.sdk.AppLovinSdkConfiguration;
import com.applovin.sdk.AppLovinSdkInitializationConfiguration;
import com.applovin.sdk.AppLovinTermsAndPrivacyPolicyFlowSettings;
import com.shatteredpixel.shatteredpixeldungeon.services.ads.Ads;
import com.shatteredpixel.shatteredpixeldungeon.services.ads.AdsService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

//AppLovin MAX interstitials; Ads in core decides when they are shown
public class AndroidAds extends AdsService {

	private static final int MAX_RETRY_EXPONENT = 6;

	//the application context, not the launcher, since Ads.service outlives a recreated launcher
	private final Context context;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private Interstitial launch;
	private Interstitial betweenFloors;
	private boolean betweenFloorsStarted;

	public AndroidAds(Context context) {
		this.context = context.getApplicationContext();
	}

	//debugGdpr: debug builds only, to see the consent flow outside the EU
	public void start(boolean debugGdpr, boolean showDebugger) {
		AppLovinSdk sdk = AppLovinSdk.getInstance(context);

		//the consent flow has to be configured before the SDK is initialized
		AppLovinTermsAndPrivacyPolicyFlowSettings consent = sdk.getSettings().getTermsAndPrivacyPolicyFlowSettings();
		consent.setEnabled(true);
		consent.setPrivacyPolicyUri(Uri.parse(BuildConfig.PRIVACY_POLICY_URL));
		if (BuildConfig.DEBUG && debugGdpr) {
			consent.setDebugUserGeography(AppLovinSdkConfiguration.ConsentFlowUserGeography.GDPR);
		}

		AppLovinSdkInitializationConfiguration.Builder config = AppLovinSdkInitializationConfiguration
				.builder(BuildConfig.APPLOVIN_SDK_KEY)
				.setMediationProvider(AppLovinMediationProvider.MAX)
				.setAdUnitIds(Arrays.asList(BuildConfig.APPLOVIN_LAUNCH_AD_UNIT_ID,
						BuildConfig.APPLOVIN_BETWEEN_FLOORS_AD_UNIT_ID));
		if (BuildConfig.DEBUG) {
			config.setTestDeviceAdvertisingIds(testDevices());
		}

		sdk.initialize(config.build(), sdkConfig -> {
			launch = new Interstitial(BuildConfig.APPLOVIN_LAUNCH_AD_UNIT_ID, "launch", true);
			betweenFloors = new Interstitial(BuildConfig.APPLOVIN_BETWEEN_FLOORS_AD_UNIT_ID, "between_floors", false);
			//MAX drops a second load of the same ad unit while one is in progress, and the
			// placements may share a unit, so the between-floors ad waits for the launch ad
			launch.load();
			if (BuildConfig.DEBUG && showDebugger) {
				sdk.showMediationDebugger();
			}
		});
	}

	private static List<String> testDevices() {
		List<String> ids = new ArrayList<>();
		for (String id : BuildConfig.APPLOVIN_TEST_DEVICE_GAIDS.split(",")) {
			if (!id.trim().isEmpty()) ids.add(id.trim());
		}
		return ids;
	}

	//the launch ad has been shown, has failed, or came too late
	private void launchDone() {
		if (!betweenFloorsStarted) {
			betweenFloorsStarted = true;
			betweenFloors.load();
		}
	}

	private Interstitial interstitial(Placement placement) {
		return placement == Placement.LAUNCH ? launch : betweenFloors;
	}

	@Override
	public boolean isReady(Placement placement) {
		Interstitial ad = interstitial(placement);
		return ad != null && ad.ready;
	}

	@Override
	public void show(Placement placement) {
		Interstitial ad = interstitial(placement);
		if (ad == null) return;
		ad.ready = false;
		//MAX must be called on the main thread; floors are reached on the game's render thread
		handler.post(() -> {
			Activity activity = AndroidLauncher.instance;
			if (activity != null && !activity.isFinishing() && ad.ad.isReady()) {
				ad.ad.showAd(ad.placementName, activity);
			} else if (!ad.once && ad.ad.isReady()) {
				//no launcher to show it in; keep it for the next floor
				ad.ready = true;
			} else {
				ad.finished();
			}
		});
	}

	private class Interstitial implements MaxAdListener {

		private final MaxInterstitialAd ad;
		private final String placementName;
		//the launch ad is shown at most once, so it is not reloaded after it is shown
		private final boolean once;
		private int retryAttempt;
		volatile boolean ready;

		Interstitial(String adUnitId, String placementName, boolean once) {
			this.ad = new MaxInterstitialAd(adUnitId);
			this.placementName = placementName;
			this.once = once;
			ad.setListener(this);
		}

		void load() {
			ad.loadAd();
		}

		@Override
		public void onAdLoaded(MaxAd maxAd) {
			retryAttempt = 0;
			ready = true;
			if (once && !Ads.launchAdLoaded()) {
				//loaded too late for the launch; the run has started
				finished();
			}
		}

		@Override
		public void onAdLoadFailed(String adUnitId, MaxError error) {
			//retry with exponential backoff, up to 64 seconds
			retryAttempt = Math.min(retryAttempt + 1, MAX_RETRY_EXPONENT);
			long delayMs = TimeUnit.SECONDS.toMillis(1L << retryAttempt);
			handler.postDelayed(() -> {
				if (!once || Ads.onLaunchScreen()) ad.loadAd();
				else                               finished();
			}, delayMs);
		}

		@Override
		public void onAdDisplayed(MaxAd maxAd) {
		}

		@Override
		public void onAdHidden(MaxAd maxAd) {
			finished();
		}

		@Override
		public void onAdClicked(MaxAd maxAd) {
		}

		@Override
		public void onAdDisplayFailed(MaxAd maxAd, MaxError error) {
			finished();
		}

		private void finished() {
			ready = false;
			if (once) {
				ad.destroy();
				launchDone();
			} else {
				ad.loadAd();
			}
		}
	}
}
