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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

//an AppLovin MAX interstitial, on one ad unit for every placement; Ads in core decides when it is shown
public class AndroidAds extends AdsService implements MaxAdListener {

	private static final int MAX_RETRY_EXPONENT = 6;

	//the application context, not the launcher, since Ads.service outlives a recreated launcher
	private final Context context;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private MaxInterstitialAd interstitial;
	private int retryAttempt;
	private volatile boolean ready;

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
				.setAdUnitIds(Collections.singletonList(BuildConfig.APPLOVIN_INTERSTITIAL_AD_UNIT_ID));
		if (BuildConfig.DEBUG) {
			config.setTestDeviceAdvertisingIds(testDevices());
		}

		sdk.initialize(config.build(), sdkConfig -> {
			interstitial = new MaxInterstitialAd(BuildConfig.APPLOVIN_INTERSTITIAL_AD_UNIT_ID);
			interstitial.setListener(this);
			interstitial.loadAd();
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

	private static String placementName(Placement placement) {
		return placement == Placement.LAUNCH ? "launch" : "between_floors";
	}

	@Override
	public boolean isReady() {
		return ready;
	}

	@Override
	public void show(Placement placement) {
		if (interstitial == null || !interstitial.isReady()) return;
		Activity activity = AndroidLauncher.instance;
		//with no launcher to show it in, the ad stays loaded for the next placement
		if (activity == null || activity.isFinishing()) return;
		ready = false;
		interstitial.showAd(placementName(placement), activity);
	}

	@Override
	public void onAdLoaded(MaxAd maxAd) {
		retryAttempt = 0;
		ready = true;
		Ads.adLoaded();
	}

	@Override
	public void onAdLoadFailed(String adUnitId, MaxError error) {
		ready = false;
		//retry with exponential backoff, up to 64 seconds
		retryAttempt = Math.min(retryAttempt + 1, MAX_RETRY_EXPONENT);
		long delayMs = TimeUnit.SECONDS.toMillis(1L << retryAttempt);
		handler.postDelayed(() -> interstitial.loadAd(), delayMs);
	}

	@Override
	public void onAdDisplayed(MaxAd maxAd) {
	}

	@Override
	public void onAdHidden(MaxAd maxAd) {
		ready = false;
		interstitial.loadAd();
	}

	@Override
	public void onAdClicked(MaxAd maxAd) {
	}

	@Override
	public void onAdDisplayFailed(MaxAd maxAd, MaxError error) {
		ready = false;
		interstitial.loadAd();
	}
}
